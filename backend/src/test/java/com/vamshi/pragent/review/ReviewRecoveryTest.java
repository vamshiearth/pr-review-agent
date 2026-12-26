package com.vamshi.pragent.review;

import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.JobStatus;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.repo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.vamshi.pragent.repo.ReviewJobRepository.UNFINISHED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A review interrupted by a restart must finish once, or say why it did not. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:recoverydb;DB_CLOSE_DELAY=-1",
    "pragent.recovery.initial-delay-ms=86400000"   // the tests call recover() themselves
})
@ActiveProfiles("test")
class ReviewRecoveryTest {
  private static final String DIFF = String.join("\n",
      "diff --git a/src/A.java b/src/A.java", "--- a/src/A.java", "+++ b/src/A.java",
      "@@ -1,1 +1,2 @@", " class A {", "+  String password = \"hunter2secret\";", " }");

  @Autowired ReviewDispatcher dispatcher;
  @Autowired InstallationRepository installations;
  @Autowired RepositoryRecordRepository repositories;
  @Autowired PullRequestRepository pullRequests;
  @Autowired ReviewJobRepository jobs;
  @Autowired FindingRepository findings;
  @MockBean GitHubClient gh;

  private PullRequestRecord pr;
  private int number = 6;

  @BeforeEach void seed() throws Exception {
    number = 6; findings.deleteAll(); jobs.deleteAll(); pullRequests.deleteAll(); repositories.deleteAll(); installations.deleteAll();
    var installation = new Installation();
    installation.githubInstallationId = 42L; installation.accountLogin = "owner";
    installations.save(installation);
    var repo = new RepositoryRecord();
    repo.installation = installation; repo.githubRepoId = 43L; repo.fullName = "owner/repo";
    repositories.save(repo);
    pr = new PullRequestRecord();
    pr.repository = repo; pr.githubPrNumber = 6; pr.headSha = "abc123"; pr.baseBranch = "main";
    pullRequests.save(pr);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(DIFF);
    when(gh.findReview(anyLong(), anyString(), anyInt(), anyString())).thenReturn(null);
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(99L);
  }

  @Test void interruptedReviewFinishesWithoutRepeatingFindings() throws Exception {
    Long normal = job(JobStatus.QUEUED, 0, "abc123");
    dispatcher.dispatch(normal);
    long expected = findings.countByReviewJob(finished(normal));
    assertTrue(expected > 0);

    Long interrupted = job(JobStatus.RUNNING, 1, "abc123");
    leftoverFinding(interrupted);
    goQuiet(interrupted);
    dispatcher.recover();

    var job = finished(interrupted);
    assertEquals(JobStatus.DONE, job.status);
    assertEquals(2, job.attempts);
    assertEquals(99L, job.githubReviewId);
    assertEquals(expected, findings.countByReviewJob(job));
    verify(gh).postReview(anyLong(), anyString(), anyInt(), anyString(),
        contains("<!-- pr-review-agent job " + interrupted + " -->"), anyList());
  }

  @Test void reviewPostedJustBeforeTheInterruptionIsNotPostedAgain() throws Exception {
    Long id = job(JobStatus.RUNNING, 1, "abc123");
    goQuiet(id);
    when(gh.findReview(42L, "owner/repo", 7, "<!-- pr-review-agent job " + id + " -->")).thenReturn(77L);

    dispatcher.recover();

    var job = finished(id);
    assertEquals(JobStatus.DONE, job.status);
    assertEquals(77L, job.githubReviewId);
    verify(gh, never()).postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList());
  }

  @Test void jobStillBeingWorkedOnIsLeftAlone() {
    Long id = job(JobStatus.RUNNING, 1, "abc123");
    dispatcher.recover();
    assertEquals(JobStatus.RUNNING, jobs.findById(id).orElseThrow().status);
    verifyNoInteractions(gh);
  }

  @Test void hopelessJobsFailWithAReasonAndAreNotPosted() {
    Long old = job(JobStatus.QUEUED, 0, "abc123");
    var row = jobs.findById(old).orElseThrow();
    row.createdAt = Instant.now().minus(Duration.ofDays(2));
    jobs.save(row);
    Long replaced = job(JobStatus.RUNNING, 1, "an-older-commit");
    Long repeated = job(JobStatus.RUNNING, 3, "abc123");
    List.of(old, replaced, repeated).forEach(this::goQuiet);

    dispatcher.recover();

    assertFailed(old, "Interrupted, and too old to resume");
    var row2 = jobs.findById(replaced).orElseThrow();
    assertEquals(JobStatus.REPLACED, row2.status);
    assertEquals("A newer push took its place", row2.errorMessage);
    assertFailed(repeated, "Interrupted 3 times");
    verifyNoInteractions(gh);
  }

  @Test void onlyOneInstanceCanTakeOverAJob() throws Exception {
    var pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 20; round++) {
        Long id = job(JobStatus.RUNNING, 1, "abc123");
        goQuiet(id);
        var start = new CyclicBarrier(2);
        Future<Integer> a = pool.submit(() -> { start.await(); return claim(id); });
        Future<Integer> b = pool.submit(() -> { start.await(); return claim(id); });
        assertEquals(1, a.get() + b.get(), "round " + round);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private int claim(Long id) {
    var now = Instant.now();
    return jobs.claimAbandoned(id, UNFINISHED, now.minus(ReviewDispatcher.QUIET), now);
  }

  private Long job(JobStatus status, int attempts, String sha) {
    var pr = new PullRequestRecord();
    pr.repository = this.pr.repository; pr.githubPrNumber = ++number; pr.headSha = this.pr.headSha; pr.baseBranch = "main";
    pullRequests.save(pr);
    var job = new ReviewJob();
    job.pullRequest = pr; job.headSha = sha; job.status = status; job.attempts = attempts;
    return jobs.save(job).id;
  }

  private void goQuiet(Long id) {
    assertEquals(1, jobs.heartbeat(List.of(id), UNFINISHED, Instant.now().minus(Duration.ofMinutes(10))));
  }

  private void leftoverFinding(Long jobId) {
    var f = new Finding();
    f.reviewJob = jobs.findById(jobId).orElseThrow();
    f.filePath = "src/A.java"; f.severity = Enums.Severity.NIT; f.category = Enums.Category.STYLE;
    f.message = "from the interrupted attempt";
    findings.save(f);
  }

  private ReviewJob finished(Long id) throws InterruptedException {
    for (int i = 0; i < 100; i++) {
      var job = jobs.findById(id).orElseThrow();
      if (!UNFINISHED.contains(job.status)) return job;
      Thread.sleep(50);
    }
    return fail("job " + id + " did not finish");
  }

  private void assertFailed(Long id, String reason) {
    var job = jobs.findById(id).orElseThrow();
    assertEquals(JobStatus.FAILED, job.status);
    assertEquals(reason, job.errorMessage);
    assertNotNull(job.finishedAt);
  }
}
