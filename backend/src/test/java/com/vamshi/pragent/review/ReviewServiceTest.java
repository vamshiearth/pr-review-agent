package com.vamshi.pragent.review;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.*;
import com.vamshi.pragent.llm.*;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.rules.RulesEngine;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewServiceTest {
  private static final String SECRET = "  String password = \"hunter2secret\";";
  private final ReviewJobRepository jobs = mock(ReviewJobRepository.class);
  private final FindingRepository findings = mock(FindingRepository.class);
  private final PullRequestRepository pullRequests = mock(PullRequestRepository.class);
  private final GitHubClient gh = mock(GitHubClient.class);
  private final ReviewJob job = job();
  private final List<Integer> groups = Collections.synchronizedList(new ArrayList<>());
  private boolean aiOn = true;

  /** Answers for a whole group of files, like a real provider. */
  private interface Brain { List<FindingDraft> read(FileDiff file) throws Exception; }

  private static ReviewJob job() {
    var installation = new Installation(); installation.githubInstallationId = 42L; installation.accountLogin = "stranger";
    var repo = new RepositoryRecord(); repo.id = 5L; repo.installation = installation; repo.fullName = "stranger/repo";
    var pr = new PullRequestRecord(); pr.id = 6L; pr.repository = repo; pr.githubPrNumber = 7; pr.headSha = "abc123"; pr.baseBranch = "main";
    var job = new ReviewJob(); job.id = 1L; job.pullRequest = pr; job.headSha = "abc123"; job.createdAt = java.time.Instant.now();
    return job;
  }

  private static String diff(int files, String line) {
    var out = new StringBuilder();
    for (int i = 1; i <= files; i++)
      out.append("diff --git a/src/F%d.java b/src/F%d.java\n--- /dev/null\n+++ b/src/F%d.java\n@@ -0,0 +1,1 @@\n+%s\n".formatted(i, i, i, line));
    return out.toString();
  }

  private static FindingDraft warning(FileDiff file) {
    return new FindingDraft(file.path(), 1, Severity.WARNING, Category.CORRECTNESS, "about " + file.path(), null);
  }

  private void review(Brain brain) { review(brain, Runnable::run); }

  private void review(Brain brain, Executor executor) {
    var adapter = new LlmAdapter() {
      public boolean isConfigured() { return aiOn; }
      public String model() { return "test"; }
      public List<List<FindingDraft>> review(Request request) throws Exception {
        groups.add(request.files().size());
        var out = new ArrayList<List<FindingDraft>>();
        for (var file : request.files()) out.add(brain.read(file));
        return out;
      }
    };
    var props = new AppProperties(null, null, new AppProperties.Review(12000, 50, 10, 30000, 6, 25),
        new AppProperties.Oauth("", "", "", "https://site.example/"), null);
    new ReviewService(jobs, findings, pullRequests, mock(RepositoryRecordRepository.class), gh, new DiffParser(), new RulesEngine(),
        new LlmReviewer(List.of(adapter), new ProviderPolicy(8, 60000, 0, 1, 2)), mock(PatternRetriever.class), mock(RepoIndexer.class),
        new RiskScorer(), props, executor).runReview(1L);
  }

  @BeforeEach void found() throws Exception {
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(1, SECRET));
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(99L);
  }

  private String posted() throws Exception {
    var text = ArgumentCaptor.forClass(String.class);
    verify(gh, atLeastOnce()).postReview(eq(42L), eq("stranger/repo"), eq(7), eq("abc123"), text.capture(), anyList());
    return text.getValue();
  }

  @SuppressWarnings("unchecked") private List<Map<String, Object>> comments() throws Exception {
    ArgumentCaptor<List<Map<String, Object>>> comments = ArgumentCaptor.forClass(List.class);
    verify(gh, atLeastOnce()).postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), comments.capture());
    return comments.getValue();
  }

  @SuppressWarnings("unchecked") private List<Finding> saved() {
    ArgumentCaptor<List<Finding>> saved = ArgumentCaptor.forClass(List.class);
    verify(findings).saveAll(saved.capture());
    return saved.getValue();
  }

  @Test void filesAreReadInGroupsAndCommentsKeepTheirOrder() throws Exception {
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(24, "class F {}"));
    try (var pool = Executors.newFixedThreadPool(3)) { review(file -> List.of(warning(file)), pool); }
    assertEquals(JobStatus.DONE, job.status);
    assertEquals(ScoringMode.LLM, job.scoringMode);
    assertEquals(List.of(4, 10, 10), groups.stream().sorted().toList());
    assertEquals(3, job.trace.coverage().attempts());
    assertEquals(0, job.trace.coverage().retries());
    assertEquals("src/F24.java", job.trace.files().getLast().path());
    assertEquals(24, comments().size());
    assertEquals(24, job.aiFiles);
    assertTrue(posted().contains("The AI read all 24 files."));
    assertTrue(posted().contains("https://site.example/#/reviews/1"));
  }

  @Test void whenTheAiFailsFixedChecksReadTheFilesAndTheReviewSaysSo() throws Exception {
    review(file -> { throw new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS); });
    assertEquals(JobStatus.DONE, job.status);
    assertEquals(ScoringMode.RULES, job.scoringMode);
    assertEquals(25, job.riskScore);
    assertEquals(1, job.trace.coverage().fallbackFiles());
    assertTrue(posted().contains("The AI did not answer, so fixed checks read the file (its quota is used up for now)."));
  }

  @Test void oneFileTheAiCannotAnswerForDoesNotCostTheOthersTheirReview() throws Exception {
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(4, "class F {}"));
    review(file -> {
      if (file.path().endsWith("F2.java")) throw unreadable();
      return List.of(warning(file));
    });
    assertEquals(ScoringMode.MIXED, job.scoringMode);
    assertEquals(3, job.trace.coverage().llmFiles());
    assertEquals(ScoringMode.RULES, job.trace.files().get(1).engine());
    assertEquals("INVALID_RESPONSE", job.trace.files().get(1).failure());
    assertTrue(posted().contains("The AI read 3 of 4 files."));
  }

  private static Exception unreadable() throws Exception {
    var type = Class.forName("com.vamshi.pragent.llm.InvalidModelResponse").getDeclaredConstructor();
    type.setAccessible(true);
    return (Exception) type.newInstance();
  }

  @Test void secretsAreFoundAlsoWhenTheAiSaysNothing() throws Exception {
    review(file -> List.of());
    assertEquals(ScoringMode.LLM, job.scoringMode);
    assertEquals(Category.SECURITY, saved().getFirst().category);
    assertEquals(ScoringMode.RULES, saved().getFirst().engine);
    assertTrue(comments().getFirst().get("body").toString().contains("```suggestion\n  String password = System.getenv(\"PASSWORD\");\n```"));
  }

  @Test void withoutAKeyNobodyIsAsked() throws Exception {
    aiOn = false;
    review(file -> { throw new AssertionError(); });
    assertEquals(0, job.trace.coverage().attempts());
    assertEquals(0, job.trace.coverage().fallbackFiles());
    assertTrue(posted().contains("The AI is switched off"));
  }

  @Test void nothingToReadIsNotACleanBill() throws Exception {
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(1, "x").replace("F1.java", "yarn.lock"));
    review(file -> List.of());
    assertNull(job.trace.coverage().percent());
    assertTrue(posted().contains("Nothing to read"));
  }

  @Test void theLimitOfFilesIsNamedAndCodeComesFirst() throws Exception {
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(1, "text").replace("F1.java", "A.md") + diff(50, "class F {}"));
    review(file -> List.of());
    assertEquals(51, job.trace.eligibleFiles());
    assertEquals(50, job.files);
    assertTrue(job.trace.files().stream().noneMatch(file -> file.path().endsWith(".md")));
    assertEquals(Set.of("queue", "config", "diff", "analysis", "persistence", "post", "total"), job.trace.timingsMs().keySet());
    assertTrue(posted().contains("1 more file was not read, because a review stops at 50."));
  }

  @Test void aNewerPushStopsTheReviewBeforeItSaysAnything() throws Exception {
    var asked = new AtomicInteger();
    when(jobs.existsByPullRequestAndIdGreaterThan(any(), any())).thenAnswer(call -> asked.incrementAndGet() > 2);
    review(file -> List.of(warning(file)));
    assertEquals(JobStatus.REPLACED, job.status);
    assertEquals("A newer push took its place", job.errorMessage);
    verify(gh, never()).postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList());
    verify(findings, never()).saveAll(anyList());
  }

  @Test void aMergedPullRequestIsNotReviewed() throws Exception {
    when(pullRequests.stateOf(6L)).thenReturn(PullRequestState.MERGED);
    review(file -> List.of());
    assertEquals(JobStatus.REPLACED, job.status);
    verify(gh, never()).fetchDiff(anyLong(), anyString(), anyInt());
  }

  @Test void whatWasSaidBeforeIsNotSaidAgainAndWhatIsFixedIsCounted() throws Exception {
    // The first review found two things with the AI.
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(2, "class F {}"));
    review(file -> List.of(warning(file)));
    var before = List.copyOf(saved());
    assertTrue(before.stream().noneMatch(finding -> finding.carried));

    // Then one file changed, and this time the AI is not there.
    var first = new ReviewJob(); first.id = 0L;
    job.status = JobStatus.QUEUED; job.attempts = 0;
    reset(findings);
    when(jobs.findFirstByPullRequestAndStatusAndIdLessThanOrderByIdDesc(any(), eq(JobStatus.DONE), eq(1L))).thenReturn(Optional.of(first));
    when(findings.findByReviewJobOrderBySeverityAscIdAsc(first)).thenReturn(before);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diff(2, "  class  F {}").replaceFirst("class {2}F \\{}", "class F { int fixed; }"));
    review(file -> { throw new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS); });

    var now = saved();
    assertEquals(1, now.size());
    assertTrue(now.getFirst().carried);
    assertEquals("src/F2.java", now.getFirst().filePath);
    assertEquals("src/F1.java", job.trace.fixed().getFirst().filePath());
    assertTrue(comments().isEmpty());
    assertTrue(posted().contains("**1 fixed**") && posted().contains("Said before, and still there (1)"));
  }

  @Test void whenGitHubRefusesTheCommentsTheyGoIntoTheText() throws Exception {
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), argThat(list -> list != null && !list.isEmpty())))
        .thenThrow(new HttpClientErrorException(HttpStatus.UNPROCESSABLE_ENTITY));
    review(file -> List.of());
    assertEquals(JobStatus.DONE, job.status);
    assertTrue(comments().isEmpty());
    assertTrue(posted().contains("`src/F1.java:1`"));
  }

  @Test void aTimeoutAfterTheReviewWentOutDoesNotPostItTwice() throws Exception {
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenThrow(new HttpServerErrorException(HttpStatus.GATEWAY_TIMEOUT));
    when(gh.findReview(anyLong(), anyString(), anyInt(), anyString())).thenReturn(77L);
    review(file -> List.of());
    assertEquals(JobStatus.DONE, job.status);
    assertEquals(77L, job.githubReviewId);
    verify(gh, times(1)).postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList());
  }

  @Test void aFailureIsExplainedWithoutWhatTheOtherSideSaid() throws Exception {
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenThrow(new IllegalStateException("sensitive upstream body"));
    review(file -> List.of());
    assertEquals(JobStatus.FAILED, job.status);
    assertEquals("GitHub did not accept the review (IllegalStateException)", job.errorMessage);
    assertEquals(1, job.trace.coverage().llmFiles());
  }
}
