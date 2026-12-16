package com.vamshi.pragent;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.llm.LlmReviewer;
 import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.PatternRetriever; import com.vamshi.pragent.llm.LlmAdapter;
import com.vamshi.pragent.repo.*; import com.vamshi.pragent.review.*; import com.vamshi.pragent.rules.*;
import org.junit.jupiter.api.Test; import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** Fix B (Dec 15, 2026 outsider audit): when the LLM blows up on every file
 *  (Gemini quota, 5xx, timeout), the review must still complete via the rules
 *  engine and be honestly re-labelled RULES — not die as a silent FAILED job. */
class ReviewServiceFallbackTest {

  static final String DIFF=String.join("\n",
    "diff --git a/src/A.java b/src/A.java",
    "--- a/src/A.java","+++ b/src/A.java",
    "@@ -1,1 +1,2 @@"," class A {","+  String password = \"hunter2secret\";"," }");

  ReviewService service(LlmAdapter llm, ReviewJobRepository jobs, FindingRepository findings,
                        GitHubClient gh, PatternRetriever patterns) {
    AppProperties props=new AppProperties(
      new AppProperties.Github("1","key","secret","https://api.github.com"),
      new AppProperties.Llm("k","https://llm.invalid/v1","model"),
      new AppProperties.Embedding(false,"m"),
      new AppProperties.Review(12000,50),
      new AppProperties.Oauth("","","",""), null);
    return new ReviewService(jobs, findings, gh, new DiffParser(), new RulesEngine(),
      new LlmReviewer(llm, new ProviderPolicy(8, 60000, 0, 1, 2)), patterns, new RiskScorer(), props, Runnable::run); }

  ReviewJob jobGraph(){
    var inst=new Installation(); inst.githubInstallationId=42L; inst.accountLogin="stranger";
    var repo=new RepositoryRecord(); repo.installation=inst; repo.fullName="stranger/repo"; repo.defaultBranch="main";
    var pr=new PullRequestRecord(); pr.repository=repo; pr.githubPrNumber=7; pr.title="t"; pr.headSha="abc123"; pr.baseBranch="main";
    var job=new ReviewJob(); job.id=1L; job.pullRequest=pr; job.headSha="abc123";
    return job; }

  @Test void llmFailureOnEveryFileFallsBackToRulesAndCompletes() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var findings=mock(FindingRepository.class);
    var gh=mock(GitHubClient.class); var patterns=mock(PatternRetriever.class);
    var llm=mock(LlmAdapter.class);
    ReviewJob job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(llm.isConfigured()).thenReturn(true);
    when(llm.reviewFile(anyString(), any(), anyString())).thenThrow(new RuntimeException("429 quota exhausted"));
    when(gh.fetchFileContent(anyLong(), anyString(), anyString(), anyString())).thenReturn(null);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(DIFF);
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(99L);

    service(llm, jobs, findings, gh, patterns).runReview(1L);

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.RULES, job.scoringMode); // honestly re-labelled
    assertEquals(99L, job.githubReviewId);
    assertNotNull(job.riskScore);
    assertTrue(job.riskScore >= 25); // the hard-coded-secret BLOCKER from the rules engine
    verify(findings).saveAll(anyList());
    assertEquals(0, job.trace.coverage().percent());
    assertEquals(1, job.trace.coverage().fallbackFiles());
    verify(gh).postReview(anyLong(),anyString(),anyInt(),anyString(),
        argThat(body -> body.contains("0/1 files (0%)") && !body.contains("no LLM key")), anyList());
    verify(gh).postReview(anyLong(), eq("stranger/repo"), eq(7), eq("abc123"), contains("RULES"), anyList()); }

  @Test void llmSuccessStaysLlmMode() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var findings=mock(FindingRepository.class);
    var gh=mock(GitHubClient.class); var patterns=mock(PatternRetriever.class);
    var llm=mock(LlmAdapter.class);
    ReviewJob job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(llm.isConfigured()).thenReturn(true);
    when(llm.reviewFile(anyString(), any(), anyString())).thenReturn(List.of(
      new FindingDraft("src/A.java", 2, Enums.Severity.WARNING, Enums.Category.CORRECTNESS, "llm finding", null, null)));
    when(gh.fetchFileContent(anyLong(), anyString(), anyString(), anyString())).thenReturn(null);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(DIFF);
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(100L);

    service(llm, jobs, findings, gh, patterns).runReview(1L);

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.LLM, job.scoringMode);
    verify(gh).postReview(anyLong(), anyString(), anyInt(), anyString(), contains("Scoring mode: **LLM**"), anyList()); }

  @Test void noKeyDoesNotCountAsFailedModelAttempt() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var gh=mock(GitHubClient.class);
    var patterns=mock(PatternRetriever.class); var llm=mock(LlmAdapter.class);
    var job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(gh.fetchDiff(anyLong(),anyString(),anyInt())).thenReturn(DIFF);
    service(llm,jobs,mock(FindingRepository.class),gh,patterns).runReview(1L);
    assertEquals(Enums.ScoringMode.RULES,job.scoringMode);
    assertEquals(0,job.trace.coverage().attempts());
    assertEquals(0,job.trace.coverage().fallbackFiles());
    assertEquals(0,job.trace.coverage().percent());
    verifyNoInteractions(patterns);
    verify(llm, never()).reviewFile(any(),any(),any());
    verify(gh).postReview(anyLong(),anyString(),anyInt(),anyString(),contains("AI was disabled"),anyList());
  }

  @Test void skippedFilesDoNotCreateImaginaryCoverage() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var gh=mock(GitHubClient.class);
    var llm=mock(LlmAdapter.class); var patterns=mock(PatternRetriever.class);
    var job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(llm.isConfigured()).thenReturn(true);
    when(gh.fetchDiff(anyLong(),anyString(),anyInt())).thenReturn(DIFF.replace("A.java","yarn.lock"));
    service(llm,jobs,mock(FindingRepository.class),gh,patterns).runReview(1L);
    assertEquals(0,job.trace.coverage().reviewedFiles());
    assertNull(job.trace.coverage().percent());
    verifyNoInteractions(patterns);
    verify(llm,never()).reviewFile(any(),any(),any());
    verify(gh).postReview(anyLong(),anyString(),anyInt(),anyString(),contains("No eligible files"),anyList());
  }

  @Test void validEmptyAnswersCountAndFileLimitIsVisible() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var gh=mock(GitHubClient.class);
    var llm=mock(LlmAdapter.class); var patterns=mock(PatternRetriever.class);
    var job=jobGraph();
    job.createdAt=java.time.Instant.now();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(llm.isConfigured()).thenReturn(true);
    when(gh.fetchDiff(anyLong(),anyString(),anyInt())).thenReturn(ReviewServiceParallelTest.diffFor(51));
    when(llm.reviewFile(any(),any(),any())).thenReturn(List.of());
    when(patterns.hasPatterns(any())).thenReturn(true);
    when(patterns.contextFor(any(),anyString())).thenReturn("example");
    service(llm,jobs,mock(FindingRepository.class),gh,patterns).runReview(1L);
    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(100, job.trace.coverage().percent());
    assertEquals(50, job.trace.coverage().llmFiles());
    assertEquals(51, job.trace.eligibleFiles());
    assertEquals(Set.of("queue","config","diff","indexCheck","analysis","persistence","post","total"),
        job.trace.timingsMs().keySet());
    verify(patterns).hasPatterns(any());
    verify(patterns,times(50)).contextFor(any(),anyString());
    verify(gh).postReview(anyLong(),anyString(),anyInt(),anyString(),contains("file limit excluded 1"),anyList());
  }

  @Test void failedGithubPostKeepsTraceWithoutExposingExceptionBody() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var gh=mock(GitHubClient.class);
    var job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(gh.fetchDiff(anyLong(),anyString(),anyInt())).thenReturn(DIFF);
    when(gh.postReview(anyLong(),anyString(),anyInt(),anyString(),anyString(),anyList()))
        .thenThrow(new IllegalStateException("sensitive upstream body"));
    service(mock(LlmAdapter.class),jobs,mock(FindingRepository.class),gh,mock(PatternRetriever.class)).runReview(1L);
    assertEquals(Enums.JobStatus.FAILED,job.status);
    assertTrue(job.errorMessage.contains("post"));
    assertFalse(job.errorMessage.contains("sensitive"));
    assertEquals(1,job.trace.coverage().rulesFiles());
    assertTrue(job.trace.timingsMs().containsKey("post"));
  }
}
