package com.vamshi.pragent;
import com.vamshi.pragent.config.AppProperties; import com.vamshi.pragent.diff.DiffParser;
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
      llm, patterns, new RiskScorer(), props, java.util.concurrent.Executors.newFixedThreadPool(4)); }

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
    when(patterns.contextFor(any(), anyString())).thenReturn("(none)");

    service(llm, jobs, findings, gh, patterns).runReview(1L);

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.RULES, job.scoringMode); // honestly re-labelled
    assertEquals(99L, job.githubReviewId);
    assertNotNull(job.riskScore);
    assertTrue(job.riskScore >= 25); // the hard-coded-secret BLOCKER from the rules engine
    verify(findings, atLeastOnce()).save(any(Finding.class));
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
    when(patterns.contextFor(any(), anyString())).thenReturn("(none)");

    service(llm, jobs, findings, gh, patterns).runReview(1L);

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.LLM, job.scoringMode);
    verify(gh).postReview(anyLong(), anyString(), anyInt(), anyString(), contains("Scoring mode: **LLM**"), anyList()); }
}
