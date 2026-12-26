package com.vamshi.pragent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vamshi.pragent.api.Sessions;
import com.vamshi.pragent.config.Housekeeping;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.review.ReviewDispatcher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** GitHub on one side and the dashboard on the other, with a real database in between. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:apidb;DB_CLOSE_DELAY=-1", "pragent.recovery.initial-delay-ms=86400000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiTest {
  @Autowired MockMvc mvc;
  @Autowired InstallationRepository installations;
  @Autowired RepositoryRecordRepository repositories;
  @Autowired PullRequestRepository pullRequests;
  @Autowired ReviewJobRepository jobs;
  @Autowired FindingRepository findings;
  @Autowired AppUserRepository users;
  @Autowired UserSessionRepository userSessions;
  @Autowired Sessions sessions;
  @Autowired Housekeeping housekeeping;
  @MockBean ReviewDispatcher dispatcher;
  @MockBean GitHubClient gh;

  Long ownerJob, privateJob, strangerJob;
  String stranger, newcomer, owner;

  @BeforeEach void seed() {
    findings.deleteAll(); jobs.deleteAll(); pullRequests.deleteAll(); repositories.deleteAll(); installations.deleteAll();
    userSessions.deleteAll(); users.deleteAll();
    var mine = installation(1001L, "vamshiearth", null);
    var theirs = installation(1002L, "someoneelse", null);
    ownerJob = job(repo(mine, 2001L, "vamshiearth/CloudPilot", false), 11, "Owner PR", Severity.BLOCKER);
    privateJob = job(repo(mine, 2003L, "vamshiearth/diary", true), 33, "Private PR", Severity.BLOCKER);
    strangerJob = job(repo(theirs, 2002L, "someoneelse/secretproj", true), 22, "Stranger PR", Severity.WARNING);
    stranger = signedIn(555L, "SomeoneElse");
    newcomer = signedIn(777L, "newcomer");
    owner = signedIn(1L, "vamshiearth");
  }

  Installation installation(Long id, String login, String by) {
    var i = new Installation(); i.githubInstallationId = id; i.accountLogin = login; i.installedBy = by; return installations.save(i);
  }

  RepositoryRecord repo(Installation installation, Long id, String name, boolean hidden) {
    var r = new RepositoryRecord(); r.installation = installation; r.githubRepoId = id; r.fullName = name; r.isPrivate = hidden; return repositories.save(r);
  }

  Long job(RepositoryRecord repo, int number, String title, Severity severity) {
    var pr = new PullRequestRecord(); pr.repository = repo; pr.githubPrNumber = number; pr.title = title; pr.author = "ada"; pr.headSha = "abc"; pr.baseBranch = "main";
    pullRequests.save(pr);
    var j = new ReviewJob(); j.pullRequest = pr; j.headSha = "abc"; j.status = JobStatus.DONE; j.riskScore = 25; j.files = 2; j.aiFiles = 1;
    j.startedAt = Instant.now().minusSeconds(12); j.finishedAt = Instant.now();
    j.trace = new ReviewTrace(true, 2, List.of(
        new ReviewTrace.FileResult("src/A.java", ScoringMode.LLM, 1, 202, 200, null, null, 1),
        new ReviewTrace.FileResult("src/B.java", ScoringMode.RULES, 3, 301, 100, 429, "HTTP_ERROR", 2)),
        Map.of("analysis", 301L, "total", 411L), 4, List.of());
    jobs.save(j);
    var f = new Finding(); f.reviewJob = j; f.filePath = "src/A.java"; f.line = 3; f.severity = severity; f.category = Category.SECURITY; f.message = "m";
    findings.save(f);
    return j.id;
  }

  String signedIn(Long id, String login) {
    var u = new AppUser(); u.githubId = id; u.login = login;
    return "Bearer " + sessions.open(users.save(u));
  }

  ResultActions ask(String path, String auth) throws Exception {
    var request = get(java.net.URI.create(path)); // keeps %23 as it is
    return mvc.perform(auth == null ? request : request.header("Authorization", auth));
  }

  // ---- who sees what

  @Test void visitorsSeeThePublicRepositoriesOfTheOwnerAndNothingElse() throws Exception {
    for (String path : List.of("/api/reviews", "/api/repositories", "/api/installations", "/api/insights"))
      ask(path, null).andExpect(status().isOk()).andExpect(content().string(allOf(containsString("CloudPilot"),
          not(containsString("diary")), not(containsString("secretproj")), not(containsString("someoneelse")))));
    ask("/api/reviews/" + ownerJob, null).andExpect(status().isOk()).andExpect(jsonPath("$.canRerun").value(false));
    ask("/api/reviews/" + privateJob, null).andExpect(status().isNotFound());
    ask("/api/reviews/" + privateJob + "/code", null).andExpect(status().isNotFound());
    ask("/api/reviews/" + strangerJob, null).andExpect(status().isNotFound());
  }

  @Test void someoneSignedInSeesOnlyTheirOwn() throws Exception {
    for (String path : List.of("/api/reviews", "/api/repositories", "/api/installations", "/api/insights")) {
      ask(path, stranger).andExpect(content().string(allOf(containsString("someoneelse"), not(containsString("vamshiearth")))));
      ask(path, newcomer).andExpect(content().string(not(anyOf(containsString("vamshiearth"), containsString("someoneelse")))));
    }
    ask("/api/reviews/" + ownerJob, stranger).andExpect(status().isNotFound());
    ask("/api/reviews", owner).andExpect(jsonPath("$", hasSize(2)));
  }

  @Test void whoeverInstalledTheAppForAnOrganizationSeesIt() throws Exception {
    job(repo(installation(1003L, "big-company", "newcomer"), 2004L, "big-company/shop", true), 5, "Org PR", Severity.NIT);
    ask("/api/reviews", newcomer).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].review.repo").value("big-company/shop"));
  }

  @Test void aSessionEndsAndIsNotShownTheExampleInstead() throws Exception {
    ask("/api/me", stranger).andExpect(jsonPath("$.login").value("SomeoneElse"));
    var session = userSessions.findById(Sessions.hash(stranger.substring(7))).orElseThrow();
    session.expiresAt = Instant.now().minusSeconds(1);
    userSessions.save(session);
    ask("/api/me", stranger).andExpect(status().isUnauthorized());
    ask("/api/reviews", stranger).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/logout").header("Authorization", newcomer)).andExpect(status().isOk());
    ask("/api/me", newcomer).andExpect(status().isUnauthorized());
  }

  @Test void signInOnlyEndsInTheBrowserItBeganIn() throws Exception {
    mvc.perform(get("/auth/callback").param("code", "c").param("state", "s")).andExpect(redirectedUrl("http://localhost:5173/#auth-error=expired"));
    mvc.perform(get("/auth/callback").param("error", "access_denied")).andExpect(redirectedUrl("http://localhost:5173/#auth-error=cancelled"));
    mvc.perform(get("/auth/github")).andExpect(redirectedUrl("http://localhost:5173/#auth-error=off"));
  }

  // ---- the dashboard

  @Test void listsCanBeSearchedAndFiltered() throws Exception {
    ask("/api/reviews?q=owner", owner).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].counts.blockers").value(1));
    ask("/api/reviews?q=%2333", owner).andExpect(jsonPath("$[0].review.title").value("Private PR"));
    ask("/api/reviews?repo=vamshiearth/diary", owner).andExpect(jsonPath("$", hasSize(1)));
    ask("/api/reviews?severity=WARNING", owner).andExpect(jsonPath("$", hasSize(0)));
    ask("/api/reviews?status=FAILED&status=RUNNING", owner).andExpect(jsonPath("$", hasSize(0)));
    ask("/api/reviews?limit=1", owner).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].review.id").value(privateJob));
    ask("/api/reviews?before=" + privateJob, owner).andExpect(jsonPath("$[0].review.id").value(ownerJob));
  }

  @Test void oneReviewComesWithItsStory() throws Exception {
    ask("/api/reviews/" + ownerJob, owner).andExpect(jsonPath("$.review.title").value("Owner PR"))
        .andExpect(jsonPath("$.coverage.percent").value(50)).andExpect(jsonPath("$.coverage.attempts").value(4))
        .andExpect(jsonPath("$.coverage.retries").value(2)).andExpect(jsonPath("$.trace.files[1].httpStatus").value(429))
        .andExpect(jsonPath("$.findings[0].line").value(3)).andExpect(jsonPath("$.history", hasSize(1)))
        .andExpect(jsonPath("$.canRerun").value(true));
  }

  @Test void codeComesFromGitHubOnceAndWithoutGeneratedFiles() throws Exception {
    when(gh.pullRequestFiles(1001L, "vamshiearth/CloudPilot", 11)).thenReturn(List.of(
        new GitHubClient.ChangedFile("src/A.java", "modified", "@@ -1 +1 @@\n+a"), new GitHubClient.ChangedFile("yarn.lock", "modified", "@@")));
    for (int i = 0; i < 2; i++) ask("/api/reviews/" + ownerJob + "/code", null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].path").value("src/A.java"));
    verify(gh, times(1)).pullRequestFiles(anyLong(), anyString(), anyInt());
  }

  @Test void aReviewCanRunAgainButOnlyForItsOwner() throws Exception {
    mvc.perform(post("/api/reviews/" + ownerJob + "/rerun")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/reviews/" + ownerJob + "/rerun").header("Authorization", stranger)).andExpect(status().isNotFound());
    for (int i = 0; i < 2; i++) mvc.perform(post("/api/reviews/" + ownerJob + "/rerun").header("Authorization", owner)).andExpect(status().isAccepted());
    verify(dispatcher, times(1)).dispatch(anyLong());
    assertEquals(4, jobs.count());
  }

  @Test void repositoriesShowTheirRulesAndTheMistakesInThem() throws Exception {
    repositories.rememberConfig(repositories.findByGithubRepoId(2001L).orElseThrow().id, "ignore_paths: [docs]");
    ask("/api/repositories", null).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].reviews").value(1))
        .andExpect(jsonPath("$[0].open.blockers").value(1)).andExpect(jsonPath("$[0].openPullRequests").value(1))
        .andExpect(jsonPath("$[0].configProblems[0]").value(containsString("There is no setting called ignore_paths")));
  }

  @Test void insightsCountOncePerFinding() throws Exception {
    ask("/api/insights?days=7", owner).andExpect(jsonPath("$.reviews", hasSize(2))).andExpect(jsonPath("$.reviews[0].seconds").value(12))
        .andExpect(jsonPath("$.categories[0].category").value("SECURITY")).andExpect(jsonPath("$.categories[0].count").value(2));
  }

  @Test void theServiceSaysHowItIs() throws Exception {
    ask("/api/health", null).andExpect(jsonPath("$.status").value("ok"));
    ask("/api/status", null).andExpect(jsonPath("$.ai.on").value(false)).andExpect(jsonPath("$.waiting").value(0))
        .andExpect(jsonPath("$.example").value("vamshiearth"));
  }

  // ---- GitHub

  private int delivery;

  ResultActions webhook(String event, Object payload) throws Exception {
    byte[] body = new ObjectMapper().writeValueAsBytes(payload);
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("test-secret".getBytes(), "HmacSHA256"));
    return mvc.perform(post("/webhooks/github").contentType(MediaType.APPLICATION_JSON).content(body)
        .header("X-Hub-Signature-256", "sha256=" + HexFormat.of().formatHex(mac.doFinal(body)))
        .header("X-GitHub-Event", event).header("X-GitHub-Delivery", UUID.randomUUID() + "-" + delivery++)).andExpect(status().isAccepted());
  }

  Map<String, Object> pullRequest(String action, String sha, boolean merged) {
    return Map.of("action", action, "installation", Map.of("id", 1001),
        "repository", Map.of("id", 2001, "full_name", "vamshiearth/CloudPilot", "private", false, "default_branch", "trunk", "owner", Map.of("login", "vamshiearth")),
        "pull_request", Map.of("number", 90, "title", "New", "user", Map.of("login", "ada"), "merged", merged, "html_url", "https://x",
            "head", Map.of("sha", sha), "base", Map.of("ref", "main")));
  }

  @Test void unsignedRequestsStopAtTheDoor() throws Exception {
    mvc.perform(post("/webhooks/github").header("X-Hub-Signature-256", "sha256=deadbeef").header("X-GitHub-Event", "ping")
        .header("X-GitHub-Delivery", "d1").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
  }

  @Test void aPushReplacesTheReviewThatWaitsAndAMergeEndsIt() throws Exception {
    webhook("pull_request", pullRequest("opened", "one", false));
    webhook("pull_request", pullRequest("synchronize", "two", false));
    webhook("pull_request", pullRequest("labeled", "two", false));
    var pr = pullRequests.findByRepositoryAndGithubPrNumber(repositories.findByGithubRepoId(2001L).orElseThrow(), 90).orElseThrow();
    assertEquals("trunk", repositories.findByGithubRepoId(2001L).orElseThrow().defaultBranch);
    assertEquals("two", pr.headSha);
    var history = jobs.history(pr);
    assertEquals(List.of(JobStatus.QUEUED, JobStatus.REPLACED), history.stream().map(ReviewRow::status).toList());
    verify(dispatcher, times(2)).dispatch(anyLong());

    webhook("pull_request", pullRequest("closed", "two", true));
    assertEquals(PullRequestState.MERGED, pullRequests.stateOf(pr.id));
    assertEquals(JobStatus.REPLACED, jobs.history(pr).getFirst().status());
    ask("/api/reviews?q=%2390", owner).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].review.error").value("The pull request was merged first"));
  }

  @Test void installingForAnOrganizationRemembersWhoDidItAndUninstallingHidesIt() throws Exception {
    var account = Map.of("id", 1009, "account", Map.of("login", "big-company", "type", "Organization"));
    var repos = List.of(Map.of("id", 2009, "full_name", "big-company/api", "private", true));
    webhook("installation", Map.of("action", "created", "installation", account, "sender", Map.of("login", "newcomer"), "repositories", repos));
    ask("/api/repositories", newcomer).andExpect(jsonPath("$[0].name").value("big-company/api")).andExpect(jsonPath("$[0].isPrivate").value(true));

    webhook("installation", Map.of("action", "suspend", "installation", account, "sender", Map.of("login", "admin")));
    ask("/api/installations", newcomer).andExpect(jsonPath("$[0].suspended").value(true));

    webhook("installation", Map.of("action", "deleted", "installation", account, "sender", Map.of("login", "newcomer")));
    ask("/api/repositories", newcomer).andExpect(jsonPath("$", hasSize(0)));
  }

  @Test void thirtyDaysAfterUninstallingNothingIsLeft() {
    var theirs = installations.findByGithubInstallationId(1002L).orElseThrow();
    theirs.removedAt = Instant.now().minus(Duration.ofDays(29));
    installations.save(theirs);
    housekeeping.clean();
    assertTrue(jobs.existsById(strangerJob));

    theirs.removedAt = Instant.now().minus(Duration.ofDays(31));
    installations.save(theirs);
    housekeeping.clean();
    assertFalse(jobs.existsById(strangerJob));
    assertTrue(repositories.findByGithubRepoId(2002L).isEmpty() && installations.findByGithubInstallationId(1002L).isEmpty());
    assertTrue(jobs.existsById(ownerJob));
  }

  @Test void whatGitHubDidNotTellUsIsAskedFor() throws Exception {
    pullRequests.findAll().forEach(pr -> pullRequests.setState(pr.id, PullRequestState.OPEN, Instant.now().minus(Duration.ofHours(2))));
    when(gh.pullRequest(1001L, "vamshiearth/CloudPilot", 11)).thenReturn(new GitHubClient.PullRequest(PullRequestState.MERGED, false));
    when(gh.pullRequest(1001L, "vamshiearth/diary", 33)).thenReturn(new GitHubClient.PullRequest(PullRequestState.OPEN, false));
    when(gh.pullRequest(1002L, "someoneelse/secretproj", 22)).thenThrow(new IllegalStateException("no access"));
    housekeeping.refresh();
    assertEquals(PullRequestState.MERGED, pullRequests.stateOf(jobs.findById(ownerJob).orElseThrow().pullRequest.id));
    assertFalse(repositories.findByGithubRepoId(2003L).orElseThrow().isPrivate);
    assertTrue(repositories.findByGithubRepoId(2002L).orElseThrow().isPrivate);
    // Asked a moment ago, so not again. Only the one that failed is.
    clearInvocations(gh);
    housekeeping.refresh();
    verify(gh, never()).pullRequest(eq(1001L), anyString(), anyInt());
    verify(gh).pullRequest(1002L, "someoneelse/secretproj", 22);
  }
}
