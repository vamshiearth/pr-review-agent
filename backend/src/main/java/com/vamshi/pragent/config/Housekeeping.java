package com.vamshi.pragent.config;

import com.vamshi.pragent.domain.Enums.PullRequestState;
import com.vamshi.pragent.domain.Installation;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.repo.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

/** Keeps the data right, and deletes what is not needed any more. Everything about an account goes 30 days after the app was uninstalled. */
@Component
public class Housekeeping {
  static final Duration KEEP = Duration.ofDays(30);
  private static final Logger log = LoggerFactory.getLogger(Housekeeping.class);
  private final InstallationRepository installations;
  private final RepositoryRecordRepository repositories;
  private final PullRequestRepository pullRequests;
  private final ReviewJobRepository jobs;
  private final FindingRepository findings;
  private final RepoChunkRepository chunks;
  private final WebhookDeliveryRepository deliveries;
  private final UserSessionRepository sessions;
  private final TransactionTemplate transaction;
  private final GitHubClient gh;
  private final AppProperties props;

  public Housekeeping(InstallationRepository installations, RepositoryRecordRepository repositories,
                      PullRequestRepository pullRequests, ReviewJobRepository jobs, FindingRepository findings,
                      RepoChunkRepository chunks, WebhookDeliveryRepository deliveries, UserSessionRepository sessions,
                      TransactionTemplate transaction, GitHubClient gh, AppProperties props) {
    this.installations = installations;
    this.repositories = repositories;
    this.pullRequests = pullRequests;
    this.jobs = jobs;
    this.findings = findings;
    this.chunks = chunks;
    this.deliveries = deliveries;
    this.sessions = sessions;
    this.transaction = transaction;
    this.gh = gh;
    this.props = props;
  }

  @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT12H")
  public void clean() {
    var before = Instant.now().minus(KEEP);
    deliveries.deleteOlderThan(before);
    sessions.deleteExpired(Instant.now());
    installations.findByRemovedAtBefore(before).forEach(this::forget);
  }

  /** GitHub sends each event once, and a sleeping server can miss it. */
  @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
  public void askGitHub() { if (props.github().appConfigured()) refresh(); }

  /** Which pull requests are still open, and whether their repository is still public. */
  public void refresh() {
    for (var pr : pullRequests.quiet(Instant.now().minus(Duration.ofHours(1)), PageRequest.of(0, 100))) {
      var repo = pr.repository;
      try {
        var now = gh.pullRequest(repo.installation.githubInstallationId, repo.fullName, pr.githubPrNumber);
        pullRequests.setState(pr.id, now == null ? PullRequestState.CLOSED : now.state(), Instant.now());
        if (now != null && now.isPrivate() != repo.isPrivate) repositories.setPrivate(repo.id, now.isPrivate());
      } catch (Exception ex) {
        log.warn("pull_request_not_refreshed id={} exception={}", pr.id, ex.getClass().getSimpleName());
      }
    }
  }

  private void forget(Installation installation) {
    transaction.executeWithoutResult(status -> {
      findings.deleteByInstallation(installation);
      jobs.deleteByInstallation(installation);
      pullRequests.deleteByInstallation(installation);
      repositories.findByInstallation(installation).forEach(chunks::deleteByRepository);
      repositories.deleteByInstallation(installation);
      installations.deleteById(installation.id);
    });
    log.info("installation_forgotten id={}", installation.id);
  }
}
