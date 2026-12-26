package com.vamshi.pragent.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.PullRequestState;
import com.vamshi.pragent.github.WebhookSignatureVerifier;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.review.ReviewDispatcher;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/**
 * Hears from GitHub. Every request must carry GitHub's signature, one delivery counts once, and the
 * answer goes out at once: the review itself runs afterwards.
 */
@RestController
@RequestMapping("/webhooks/github")
public class WebhookController {
  private final WebhookSignatureVerifier verifier;
  private final AppProperties props;
  private final InstallationRepository installations;
  private final RepositoryRecordRepository repositories;
  private final WebhookDeliveryRepository deliveries;
  private final PullRequestRepository pullRequests;
  private final ReviewJobRepository jobs;
  private final ReviewDispatcher dispatcher;
  private final ObjectMapper json = new ObjectMapper();

  public WebhookController(WebhookSignatureVerifier verifier, AppProperties props, InstallationRepository installations,
                           RepositoryRecordRepository repositories, WebhookDeliveryRepository deliveries,
                           PullRequestRepository pullRequests, ReviewJobRepository jobs, ReviewDispatcher dispatcher) {
    this.verifier = verifier;
    this.props = props;
    this.installations = installations;
    this.repositories = repositories;
    this.deliveries = deliveries;
    this.pullRequests = pullRequests;
    this.jobs = jobs;
    this.dispatcher = dispatcher;
  }

  @PostMapping
  @Transactional
  public ResponseEntity<String> receive(@RequestHeader("X-Hub-Signature-256") String signature,
                                        @RequestHeader("X-GitHub-Event") String event,
                                        @RequestHeader("X-GitHub-Delivery") String id, @RequestBody byte[] body) throws Exception {
    if (!verifier.verify(props.github().webhookSecret(), body, signature)) return ResponseEntity.status(401).body("bad signature");
    if (deliveries.existsById(id)) return ResponseEntity.accepted().body("duplicate delivery ignored");
    var delivery = new WebhookDelivery();
    delivery.deliveryId = id;
    delivery.event = event;
    deliveries.save(delivery);

    var root = json.readTree(body);
    String action = root.path("action").asText("");
    switch (event) {
      case "installation" -> installationChanged(root, action);
      case "installation_repositories" -> repositoriesChanged(root);
      case "pull_request" -> pullRequestChanged(root, action);
      default -> {}
    }
    return ResponseEntity.accepted().body("queued");
  }

  private void installationChanged(JsonNode root, String action) {
    var installation = installation(root);
    switch (action) {
      case "created" -> {
        installation.installedBy = text(root.path("sender"), "login", installation.installedBy);
        installation.removedAt = null;
        installation.suspended = false;
        root.path("repositories").forEach(repo -> repository(installation, repo));
      }
      case "deleted" -> {
        installation.removedAt = Instant.now();
        repositories.findByInstallation(installation).forEach(repo -> repo.active = false);
      }
      case "suspend" -> installation.suspended = true;
      case "unsuspend" -> installation.suspended = false;
      default -> {}
    }
  }

  private void repositoriesChanged(JsonNode root) {
    var installation = installation(root);
    root.path("repositories_added").forEach(repo -> repository(installation, repo));
    root.path("repositories_removed").forEach(repo ->
        repositories.findByGithubRepoId(repo.path("id").asLong()).ifPresent(known -> known.active = false));
  }

  private void pullRequestChanged(JsonNode root, String action) {
    var node = root.path("pull_request");
    var repo = repository(installation(root), root.path("repository"));
    int number = node.path("number").asInt();
    var pr = pullRequests.findByRepositoryAndGithubPrNumber(repo, number).orElseGet(PullRequestRecord::new);
    pr.repository = repo;
    pr.githubPrNumber = number;
    pr.title = shorten(node.path("title").asText(), 1024);
    pr.author = text(node.path("user"), "login", pr.author);
    pr.headSha = text(node.path("head"), "sha", pr.headSha);
    pr.baseBranch = text(node.path("base"), "ref", pr.baseBranch);
    pr.htmlUrl = text(node, "html_url", pr.htmlUrl);
    pr.state = !"closed".equals(action) && !"closed".equals(node.path("state").asText()) ? PullRequestState.OPEN
        : node.path("merged").asBoolean() ? PullRequestState.MERGED : PullRequestState.CLOSED;
    pullRequests.save(pr);

    switch (action) {
      case "opened", "synchronize", "reopened" -> {
        var job = new ReviewJob();
        job.pullRequest = pr;
        job.headSha = pr.headSha;
        jobs.saveAndFlush(job);
        Long id = job.id;
        jobs.replaceQueued(pr, id, "A newer push took its place", Instant.now());
        afterCommit(() -> dispatcher.dispatch(id));
      }
      case "closed" -> jobs.replaceQueued(pr, Long.MAX_VALUE,
          pr.state == PullRequestState.MERGED ? "The pull request was merged first" : "The pull request was closed first", Instant.now());
      default -> {}
    }
  }

  private Installation installation(JsonNode root) {
    var node = root.path("installation");
    long id = node.path("id").asLong();
    var installation = installations.findByGithubInstallationId(id).orElseGet(Installation::new);
    installation.githubInstallationId = id;
    // Most events carry only the id. Then the owner of the repository says whose it is.
    var account = text(node.path("account"), "login", null) != null ? node.path("account") : root.path("repository").path("owner");
    installation.accountLogin = text(account, "login", installation.accountLogin == null ? "" : installation.accountLogin);
    installation.accountType = text(account, "type", installation.accountType);
    return installations.save(installation);
  }

  private RepositoryRecord repository(Installation installation, JsonNode node) {
    long id = node.path("id").asLong();
    var repo = repositories.findByGithubRepoId(id).orElseGet(RepositoryRecord::new);
    repo.installation = installation;
    repo.githubRepoId = id;
    repo.fullName = node.path("full_name").asText();
    repo.defaultBranch = text(node, "default_branch", repo.defaultBranch); // missing in installation events
    if (node.has("private")) repo.isPrivate = node.path("private").asBoolean();
    repo.active = true;
    return repositories.save(repo);
  }

  private static String text(JsonNode node, String key, String otherwise) {
    String value = node.path(key).asText("");
    return value.isBlank() ? otherwise : value;
  }

  private static String shorten(String text, int max) { return text.length() <= max ? text : text.substring(0, max); }

  /** The review thread must be able to find the job. */
  private static void afterCommit(Runnable task) {
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override public void afterCommit() { task.run(); }
    });
  }
}
