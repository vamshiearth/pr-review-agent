package com.vamshi.pragent;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.llm.LlmReviewer;
 import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.PatternRetriever; import com.vamshi.pragent.llm.LlmAdapter;
import com.vamshi.pragent.repo.*; import com.vamshi.pragent.review.*; import com.vamshi.pragent.rules.*;
import org.junit.jupiter.api.Test; import org.mockito.ArgumentCaptor;
import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** Parallel analysis must preserve order and correctly label per-file fallback. */
class ReviewServiceParallelTest {

  static String diffFor(int nFiles){
    StringBuilder sb=new StringBuilder();
    for(int i=1;i<=nFiles;i++){
      sb.append("diff --git a/src/F").append(i).append(".java b/src/F").append(i).append(".java\n")
        .append("--- a/src/F").append(i).append(".java\n+++ b/src/F").append(i).append(".java\n")
        .append("@@ -0,0 +1,1 @@\n+ class F").append(i).append(" {}\n"); }
    return sb.toString(); }

  ReviewService service(LlmAdapter llm, ReviewJobRepository jobs, FindingRepository findings,
                        GitHubClient gh, PatternRetriever patterns, Executor exec) {
    AppProperties props=new AppProperties(
      new AppProperties.Github("1","key","secret","https://api.github.com"),
      new AppProperties.Llm("k","https://llm.invalid/v1","model"),
      new AppProperties.Embedding(false,"m"),
      new AppProperties.Review(12000,50),
      new AppProperties.Oauth("","","",""), null);
    return new ReviewService(jobs, findings, gh, new DiffParser(), new RulesEngine(),
      new LlmReviewer(llm, new ProviderPolicy(8, 60000, 0, 1, 2)), patterns, new RiskScorer(), props, exec); }

  ReviewJob jobGraph(){
    var inst=new Installation(); inst.githubInstallationId=42L; inst.accountLogin="stranger";
    var repo=new RepositoryRecord(); repo.installation=inst; repo.fullName="stranger/repo"; repo.defaultBranch="main";
    var pr=new PullRequestRecord(); pr.repository=repo; pr.githubPrNumber=7; pr.title="t"; pr.headSha="abc123"; pr.baseBranch="main";
    var job=new ReviewJob(); job.id=1L; job.pullRequest=pr; job.headSha="abc123";
    return job; }

  @Test void filesAreAnalysedInParallelAndFindingsKeepFileOrder() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var findings=mock(FindingRepository.class);
    var gh=mock(GitHubClient.class); var patterns=mock(PatternRetriever.class);
    AtomicInteger inFlight=new AtomicInteger(), maxInFlight=new AtomicInteger();
    LlmAdapter slowLlm=new LlmAdapter(){
      public boolean isConfigured(){ return true; }
      public List<FindingDraft> reviewFile(String repo, DiffParser.FileDiff file, String ctx) throws Exception {
        int now=inFlight.incrementAndGet(); maxInFlight.accumulateAndGet(now,(a,b)->Math.max(a,b));
        try{ Thread.sleep(300); } finally{ inFlight.decrementAndGet(); }
        return List.of(new FindingDraft(file.path(), 1, Enums.Severity.WARNING, Enums.Category.CORRECTNESS,
          "finding for "+file.path(), null, null)); } };
    ReviewJob job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(gh.fetchFileContent(anyLong(), anyString(), anyString(), anyString())).thenReturn(null);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diffFor(6));
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(101L);

    ExecutorService pool=Executors.newFixedThreadPool(6);
    long t0=System.nanoTime();
    service(slowLlm, jobs, findings, gh, patterns, pool).runReview(1L);
    long elapsedMs=(System.nanoTime()-t0)/1_000_000; pool.shutdown();

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.LLM, job.scoringMode);
    assertTrue(maxInFlight.get()>=3, "expected parallel fan-out, max concurrent LLM calls="+maxInFlight.get());
    assertTrue(elapsedMs < 6*300*0.7, "6 files x 300 ms must not run sequentially; took "+elapsedMs+" ms");
    // Findings keep diff (file) order even though workers finish out of order.
    @SuppressWarnings("unchecked") ArgumentCaptor<List<Map<String,Object>>> cap=ArgumentCaptor.forClass(List.class);
    verify(gh).postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), cap.capture());
    List<String> order=cap.getValue().stream().map(c->(String)c.get("path")).toList();
    assertEquals(List.of("src/F1.java","src/F2.java","src/F3.java","src/F4.java","src/F5.java","src/F6.java"), order); }

  @Test void oneSlowFileFailingFallsBackToRulesWhileOthersUseLlm() throws Exception {
    var jobs=mock(ReviewJobRepository.class); var findings=mock(FindingRepository.class);
    var gh=mock(GitHubClient.class); var patterns=mock(PatternRetriever.class);
    LlmAdapter flakyLlm=new LlmAdapter(){
      public boolean isConfigured(){ return true; }
      public List<FindingDraft> reviewFile(String repo, DiffParser.FileDiff file, String ctx) throws Exception {
        if(file.path().endsWith("F2.java")) throw new RuntimeException("429 quota");
        return List.of(new FindingDraft(file.path(), 1, Enums.Severity.NIT, Enums.Category.STYLE,
          "llm nit "+file.path(), null, null)); } };
    ReviewJob job=jobGraph();
    when(jobs.findById(1L)).thenReturn(Optional.of(job));
    when(gh.fetchFileContent(anyLong(), anyString(), anyString(), anyString())).thenReturn(null);
    when(gh.fetchDiff(anyLong(), anyString(), anyInt())).thenReturn(diffFor(3));
    when(gh.postReview(anyLong(), anyString(), anyInt(), anyString(), anyString(), anyList())).thenReturn(102L);

    ExecutorService pool=Executors.newFixedThreadPool(3);
    service(flakyLlm, jobs, findings, gh, patterns, pool).runReview(1L); pool.shutdown();

    assertEquals(Enums.JobStatus.DONE, job.status);
    assertEquals(Enums.ScoringMode.MIXED, job.scoringMode); // F1/F3 answered by the LLM
    verify(findings).saveAll(argThat(items -> ((List<?>) items).size() >= 2));
    assertEquals(2,job.trace.coverage().llmFiles());
    assertEquals(1,job.trace.coverage().fallbackFiles());
    assertEquals(67,job.trace.coverage().percent());
    assertEquals("src/F2.java",job.trace.files().get(1).path());
    assertEquals(Enums.ScoringMode.RULES,job.trace.files().get(1).engine());
    verify(gh).postReview(anyLong(),anyString(),anyInt(),anyString(),contains("2/3 files (67%)"),anyList());
    verify(patterns,times(1)).hasPatterns(any());
    verify(patterns,never()).contextFor(any(),anyString()); }
}
