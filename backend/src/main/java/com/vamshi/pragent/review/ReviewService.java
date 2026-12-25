package com.vamshi.pragent.review;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.PatternRetriever;
import com.vamshi.pragent.llm.LlmReviewer;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.rules.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class ReviewService {
  private static final Logger log = LoggerFactory.getLogger(ReviewService.class);
  private final ReviewJobRepository jobs;
  private final FindingRepository findings;
  private final GitHubClient gh;
  private final DiffParser diff;
  private final RulesEngine rules;
  private final LlmReviewer llm;
  private final PatternRetriever patterns;
  private final RiskScorer scorer;
  private final AppProperties props;
  private final Executor fileExecutor;

  public ReviewService(ReviewJobRepository jobs, FindingRepository findings, GitHubClient gh,
                       DiffParser diff, RulesEngine rules, LlmReviewer llm, PatternRetriever patterns,
                       RiskScorer scorer, AppProperties props, @Qualifier("fileExecutor") Executor fileExecutor) {
    this.jobs = jobs;
    this.findings = findings;
    this.gh = gh;
    this.diff = diff;
    this.rules = rules;
    this.llm = llm;
    this.patterns = patterns;
    this.scorer = scorer;
    this.props = props;
    this.fileExecutor = fileExecutor;
  }

  private record FileOutcome(List<FindingDraft> drafts, ReviewTrace.FileResult report) {}

  private FileOutcome reviewFile(long jobId, int index, RepositoryRecord repo, DiffParser.FileDiff file,
                                 PrAgentConfig cfg, boolean configured, boolean indexed) {
    long start = System.nanoTime();
    String ctx = PatternRetriever.NO_PATTERNS;
    if (indexed) {
      try {
        ctx = patterns.contextFor(repo, file.path());
      } catch (RuntimeException ex) {
        log.warn("context_failed job={} fileIndex={} exception={}", jobId, index, ex.getClass().getSimpleName());
        ctx = "(pattern context unavailable)";
      }
    }
    var answer = configured ? llm.review(jobId, index, repo.fullName, file, ctx) : null;
    boolean ai = answer != null && answer.valid();
    // Do not report a clean review when both engines failed.
    List<FindingDraft> drafts = ai ? answer.drafts() : rules.reviewFile(file, cfg);
    List<FindingDraft> out = new ArrayList<>();
    for (var d : drafts) {
      var severity = cfg.applyOverride(d.category(), d.severity());
      if (cfg.isDisabled(d.category()) || cfg.belowMin(severity)) continue;
      out.add(new FindingDraft(d.filePath(), d.line(), severity, d.category(), d.message(), d.suggestedFix(),
          ai && !ctx.startsWith("(") ? "Pattern context retrieved from " + repo.fullName + " indexed files"
              : d.patternReference()));
    }
    var report = new ReviewTrace.FileResult(file.path(), ai ? ScoringMode.LLM : ScoringMode.RULES,
        configured ? answer.attempts() : 0, elapsedMs(start), configured ? answer.providerMs() : 0,
        configured ? answer.httpStatus() : null, configured ? answer.failure() : null);
    return new FileOutcome(out, report);
  }

  // Keep DB transactions inside repository operations. Neither a provider wait nor a
  // GitHub request should occupy a database connection for the duration of a review.
  // ReviewDispatcher runs this on a review thread.
  public void runReview(Long jobId) {
    ReviewJob job = jobs.findById(jobId).orElseThrow();
    if (job.status == JobStatus.DONE || job.status == JobStatus.FAILED) return;
    boolean resumed = ++job.attempts > 1;
    long started = System.nanoTime();
    job.startedAt = Instant.now();
    job.status = JobStatus.RUNNING;
    jobs.save(job);
    boolean configured = llm.isConfigured();
    var timings = new LinkedHashMap<String, Long>();
    if (job.createdAt != null) timings.put("queue", Math.max(0, Duration.between(job.createdAt, job.startedAt).toMillis()));
    List<ReviewTrace.FileResult> reports = new ArrayList<>();
    Integer eligibleCount = null;
    String stage = "config";
    long mark = System.nanoTime();
    try {
      var pr = job.pullRequest;
      var repo = pr.repository;
      long inst = repo.installation.githubInstallationId;
      var cfg = PrAgentConfig.parse(gh.fetchFileContent(inst, repo.fullName, ".pr-agent.yaml",
          pr.baseBranch == null ? "main" : pr.baseBranch));
      timings.put(stage, elapsedMs(mark));

      stage = "diff";
      mark = System.nanoTime();
      var eligible = diff.parse(gh.fetchDiff(inst, repo.fullName, pr.githubPrNumber)).stream()
          .filter(f -> diff.isReviewable(f.path()) && !cfg.isIgnored(f.path())).toList();
      eligibleCount = eligible.size();
      var files = eligible.stream().limit(props.review().maxFiles()).toList();
      timings.put(stage, elapsedMs(mark));

      stage = "indexCheck";
      mark = System.nanoTime();
      boolean indexed = configured && !files.isEmpty() && hasPatterns(repo, jobId);
      timings.put(stage, elapsedMs(mark));

      stage = "analysis";
      mark = System.nanoTime();
      List<CompletableFuture<FileOutcome>> pending = new ArrayList<>();
      for (var file : files) {
        int index = pending.size() + 1;
        pending.add(CompletableFuture.supplyAsync(
            () -> reviewFile(jobId, index, repo, file, cfg, configured, indexed), fileExecutor));
      }
      // Wait for all tasks, then gather in diff order regardless of completion order.
      CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).join();
      List<FindingDraft> all = new ArrayList<>();
      for (var future : pending) {
        var result = future.join();
        reports.add(result.report());
        all.addAll(result.drafts());
      }
      timings.put(stage, elapsedMs(mark));
      var trace = new ReviewTrace(configured, eligibleCount, reports, timings);
      var coverage = trace.coverage();
      job.scoringMode = coverage.mode();

      stage = "persistence";
      mark = System.nanoTime();
      job.riskScore = scorer.score(all);
      // An interrupted attempt may already have saved its findings.
      if (resumed) findings.deleteAll(findings.findByReviewJobOrderBySeverityAscIdAsc(job));
      findings.saveAll(all.stream().map(d -> finding(job, d)).toList());
      timings.put(stage, elapsedMs(mark));

      stage = "post";
      mark = System.nanoTime();
      // It may also have posted its review, so look for this job's marker before posting again.
      String marker = "<!-- pr-review-agent job " + job.id + " -->";
      Long posted = resumed ? gh.findReview(inst, repo.fullName, pr.githubPrNumber, marker) : null;
      job.githubReviewId = posted != null ? posted
          : gh.postReview(inst, repo.fullName, pr.githubPrNumber, job.headSha,
              summary(job.riskScore, all, trace) + "\n\n" + marker, inlineComments(files, all));
      timings.put(stage, elapsedMs(mark));
      job.status = JobStatus.DONE;
    } catch (Exception ex) {
      timings.put(stage, elapsedMs(mark));
      job.status = JobStatus.FAILED;
      Throwable error = ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
      job.errorMessage = "Review failed during " + stage + " (" + error.getClass().getSimpleName() + ")";
      log.error("review_failed job={} stage={} exception={}", jobId, stage, error.getClass().getSimpleName());
    }
    job.finishedAt = Instant.now();
    timings.put("total", elapsedMs(started));
    job.trace = new ReviewTrace(configured, eligibleCount, reports, timings);
    jobs.save(job);
    log.info("review_finished job={} status={} mode={} coverage={} timingsMs={}",
        jobId, job.status, job.scoringMode, job.trace.coverage(), timings);
  }

  private boolean hasPatterns(RepositoryRecord repo, long jobId) {
    try {
      return patterns.hasPatterns(repo);
    } catch (RuntimeException ex) {
      log.warn("index_check_failed job={} exception={}", jobId, ex.getClass().getSimpleName());
      return false;
    }
  }

  private static long elapsedMs(long start) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
  }

  private static Finding finding(ReviewJob job, FindingDraft d) {
    var f = new Finding();
    f.reviewJob = job;
    f.filePath = d.filePath();
    f.line = d.line();
    f.severity = d.severity();
    f.category = d.category();
    f.message = d.message();
    f.suggestedFix = d.suggestedFix();
    f.patternReference = d.patternReference();
    return f;
  }

  private static List<Map<String,Object>> inlineComments(List<DiffParser.FileDiff> files, List<FindingDraft> all) {
    Set<String> added = new HashSet<>();
    files.forEach(file -> file.addedLines().forEach(line -> added.add(file.path() + ":" + line.newLine())));
    List<Map<String,Object>> comments = new ArrayList<>();
    for (var d : all) {
      if (d.line() == null || !added.contains(d.filePath() + ":" + d.line())) continue;
      String body = "**[" + d.severity() + "] " + d.category() + "** — " + d.message();
      if (d.suggestedFix() != null && !d.suggestedFix().isBlank())
        body += "\n\n```suggestion\n" + d.suggestedFix() + "\n```";
      comments.add(Map.of("path", d.filePath(), "line", d.line(), "side", "RIGHT", "body", body));
    }
    return comments;
  }

  private String summary(int risk, List<FindingDraft> all, ReviewTrace trace) {
    long blockers = all.stream().filter(d -> d.severity() == Severity.BLOCKER).count();
    long warnings = all.stream().filter(d -> d.severity() == Severity.WARNING).count();
    long nits = all.size() - blockers - warnings;
    var c = trace.coverage();
    String detail = c.reviewedFiles() == 0 ? "No eligible files were reviewed."
        : "AI coverage: **" + c.llmFiles() + "/" + c.reviewedFiles() + " files (" + c.percent()
            + "%)** · Rules: " + c.rulesFiles() + " · Retries: " + c.retries();
    if (c.reviewedFiles() > 0 && !trace.llmConfigured())
      detail += "\n\nAI was disabled for this review.";
    if (c.fallbackFiles() > 0)
      detail += "\n\nStatic checks covered " + c.fallbackFiles()
          + (c.fallbackFiles() == 1 ? " file" : " files") + " without a usable model response.";
    if (trace.eligibleFiles() > c.reviewedFiles())
      detail += "\n\nThe file limit excluded " + (trace.eligibleFiles() - c.reviewedFiles())
          + (trace.eligibleFiles() - c.reviewedFiles() == 1 ? " eligible file." : " eligible files.");
    return "## PR Review Agent\n\n**Risk score: " + risk + "/100 (" + scorer.label(risk)
        + ")** · Blockers: " + blockers + " · Warnings: " + warnings + " · Nits: " + nits
        + "\n\nScoring mode: **" + c.mode() + "**\n\n" + detail
        + "\n\nFindings are advisory and do not replace human review.";
  }
}
