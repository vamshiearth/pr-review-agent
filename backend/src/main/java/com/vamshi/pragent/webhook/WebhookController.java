
package com.vamshi.pragent.webhook;
import com.fasterxml.jackson.databind.*; import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.github.WebhookSignatureVerifier;
import com.vamshi.pragent.repo.*; import com.vamshi.pragent.review.ReviewDispatcher;
import org.springframework.http.*; import org.springframework.web.bind.annotation.*; import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
/** GitHub App webhook receiver.
 *  - Verifies X-Hub-Signature-256 against GITHUB_WEBHOOK_SECRET (401 on mismatch)
 *  - Idempotent: X-GitHub-Delivery is stored; duplicate deliveries are acked, not reprocessed
 *  - Handles installation / installation_repositories / pull_request events
 *  - Returns 202 immediately; the review itself runs async. */
@RestController @RequestMapping("/webhooks/github")
public class WebhookController {
  private final WebhookSignatureVerifier verifier; private final AppProperties props; private final ObjectMapper json=new ObjectMapper();
  private final InstallationRepository installations; private final RepositoryRecordRepository repositories;
  private final WebhookDeliveryRepository deliveries; private final PullRequestRepository prs; private final ReviewJobRepository jobs; private final ReviewDispatcher dispatcher;
  public WebhookController(WebhookSignatureVerifier v, AppProperties p, InstallationRepository i, RepositoryRecordRepository r,
    WebhookDeliveryRepository d, PullRequestRepository prs, ReviewJobRepository j, ReviewDispatcher disp){
    verifier=v; props=p; installations=i; repositories=r; deliveries=d; this.prs=prs; jobs=j; dispatcher=disp; }

  @PostMapping @Transactional public ResponseEntity<String> receive(@RequestHeader("X-Hub-Signature-256") String sig,
      @RequestHeader("X-GitHub-Event") String event, @RequestHeader("X-GitHub-Delivery") String deliveryId,
      @RequestBody byte[] raw) throws Exception {
    if(!verifier.verify(props.github().webhookSecret(), raw, sig)) return ResponseEntity.status(401).body("bad signature");
    if(deliveries.existsById(deliveryId)) return ResponseEntity.accepted().body("duplicate delivery ignored");
    var d=new WebhookDelivery(); d.deliveryId=deliveryId; d.event=event; deliveries.save(d);
    JsonNode root=json.readTree(raw); String action=root.path("action").asText("");
    switch(event){
      case "installation" -> handleInstallation(root, action);
      case "installation_repositories" -> handleInstallationRepos(root);
      case "pull_request" -> { if(Set.of("opened","synchronize","reopened").contains(action)) handlePr(root); }
      default -> { } }
    return ResponseEntity.accepted().body("queued"); }

  private Installation upsertInstallation(JsonNode root){
    JsonNode inst=root.path("installation"); long ghId=inst.path("id").asLong();
    var i=installations.findByGithubInstallationId(ghId).orElseGet(Installation::new);
    i.githubInstallationId=ghId;
    // Pull request deliveries can contain only installation.id. Preserve the owner
    // used for dashboard visibility instead of overwriting it with an empty login.
    JsonNode account=inst.path("account");
    if (account.path("login").asText("").isBlank() && (i.accountLogin==null || i.accountLogin.isBlank()))
      account=root.path("repository").path("owner");
    String login=account.path("login").asText("");
    if (!login.isBlank()) {
      i.accountLogin=login;
      i.accountType=account.path("type").asText(i.accountType);
    }
    if (i.accountLogin==null) i.accountLogin="";
    installations.save(i); return i; }
  private RepositoryRecord upsertRepo(Installation inst, JsonNode repoNode){
    long ghId=repoNode.path("id").asLong();
    var r=repositories.findByGithubRepoId(ghId).orElseGet(RepositoryRecord::new);
    r.installation=inst; r.githubRepoId=ghId; r.fullName=repoNode.path("full_name").asText();
    r.defaultBranch=repoNode.path("default_branch").asText("main"); r.active=true; repositories.save(r); return r; }
  private void handleInstallation(JsonNode root,String action){
    var inst=upsertInstallation(root); inst.suspended="suspend".equals(action); installations.save(inst);
    if("created".equals(action)) root.path("repositories").forEach(n->upsertRepo(inst,n)); }
  private void handleInstallationRepos(JsonNode root){
    var inst=upsertInstallation(root); root.path("repositories_added").forEach(n->upsertRepo(inst,n));
    root.path("repositories_removed").forEach(n->repositories.findByGithubRepoId(n.path("id").asLong()).ifPresent(r->{r.active=false; repositories.save(r);})); }
  private void handlePr(JsonNode root){
    JsonNode repoNode=root.path("repository"); JsonNode prNode=root.path("pull_request");
    var inst=upsertInstallation(root); var repo=upsertRepo(inst, repoNode);
    int number=prNode.path("number").asInt();
    var pr=prs.findByRepositoryAndGithubPrNumber(repo, number).orElseGet(PullRequestRecord::new);
    pr.repository=repo; pr.githubPrNumber=number; pr.title=prNode.path("title").asText();
    pr.author=prNode.path("user").path("login").asText(); pr.headSha=prNode.path("head").path("sha").asText();
    pr.baseBranch=prNode.path("base").path("ref").asText(); pr.htmlUrl=prNode.path("html_url").asText(); prs.save(pr);
    var job=new ReviewJob(); job.pullRequest=pr; job.headSha=pr.headSha; jobs.save(job);
    Long jobId=job.id;
    if(TransactionSynchronizationManager.isSynchronizationActive()){
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
        @Override public void afterCommit(){ dispatcher.dispatch(jobId); } });
    } else { dispatcher.dispatch(jobId); } }
}
