package com.vamshi.pragent.review;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.PatternRetriever;
import com.vamshi.pragent.indexing.RepoIndexer;
import com.vamshi.pragent.llm.LlmAdapter.Request;
import com.vamshi.pragent.llm.LlmReviewer;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.rules.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/**
 * One review, from the diff to the comments on GitHub. ReviewDispatcher runs it on a review thread.
 *
 * Database transactions stay inside the repositories. Neither the AI nor GitHub should keep a
 * database connection busy while a review waits for them.
 */
@Service
public class ReviewService {
  private static final Logger log = LoggerFactory.getLogger(ReviewService.class);
  private final ReviewJobRepository jobs;
  private final FindingRepository findings;
  private final PullRequestRepository pullRequests;
  private final RepositoryRecordRepository repositories;
  private final GitHubClient gh;
  private final DiffParser diff;
  private final RulesEngine rules;
  private final LlmReviewer llm;
  private final PatternRetriever patterns;
  private final RepoIndexer indexer;
  private final RiskScorer scorer;
  private final AppProperties props;
  private final Executor fileExecutor;

  public ReviewService(ReviewJobRepository jobs, FindingRepository findings, PullRequestRepository pullRequests,
                       RepositoryRecordRepository repositories, GitHubClient gh, DiffParser diff, RulesEngine rules,
                       LlmReviewer llm, PatternRetriever patterns, RepoIndexer indexer, RiskScorer scorer,
                       AppProperties props, @Qualifier("fileExecutor") Executor fileExecutor) {
    this.jobs = jobs;
    this.findings = findings;
    this.pullRequests = pullRequests;
    this.repositories = repositories;
    this.gh = gh;
    this.diff = diff;
    this.rules = rules;
    this.llm = llm;
    this.patterns = patterns;
    this.indexer = indexer;
    this.scorer = scorer;
    this.props = props;
    this.fileExecutor = fileExecutor;
  }

  /** Thrown between two steps when the result would not be wanted any more. */
  private static final class NotWanted extends RuntimeException {
    NotWanted(String reason) { super(reason, null, false, false); }
  }

  private record FileOutcome(FileDiff file, List<Finding> found, ReviewTrace.FileResult report) {}

  private record GroupOutcome(List<FileOutcome> files, int requests) {}

  public void runReview(Long jobId) {
    ReviewJob job = jobs.findById(jobId).orElseThrow();
    if (job.status != JobStatus.QUEUED && job.status != JobStatus.RUNNING) return;
    boolean resumed = ++job.attempts > 1;
    long started = System.nanoTime();
    var timings = new LinkedHashMap<String, Long>();
    boolean configured = llm.isConfigured();
    List<ReviewTrace.FileResult> reports = List.of();
    List<ReviewTrace.Fixed> fixed = List.of();
    Integer eligible = null;
    int requests = 0;
    String stage = "config";
    long mark = started;
    try {
      checkWanted(job);
      job.startedAt = Instant.now();
      job.status = JobStatus.RUNNING;
      jobs.save(job);
      if (job.createdAt != null) timings.put("queue", Math.max(0, Duration.between(job.createdAt, job.startedAt).toMillis()));
      var pr = job.pullRequest;
      var repo = pr.repository;
      long inst = repo.installation.githubInstallationId;
      String configText = gh.fetchFileContent(inst, repo.fullName, PrAgentConfig.FILE,
          pr.baseBranch == null || pr.baseBranch.isBlank() ? "main" : pr.baseBranch);
      var config = PrAgentConfig.parse(configText);
      remember(repo, configText);
      mark = next(timings, stage, mark);

      stage = "diff";
      var wanted = diff.parse(gh.fetchDiff(inst, repo.fullName, pr.githubPrNumber)).stream()
          .filter(f -> diff.isReviewable(f.path()) && !config.isIgnored(f.path())).toList();
      eligible = wanted.size();
      var files = mostImportant(wanted);
      mark = next(timings, stage, mark);

      stage = "analysis";
      Supplier<String> stop = stopSign(job);
      var pending = new ArrayList<CompletableFuture<GroupOutcome>>();
      for (var group : configured ? groups(files) : files.stream().map(List::of).toList()) {
        int number = pending.size() + 1;
        pending.add(CompletableFuture.supplyAsync(() -> reviewGroup(jobId, number, repo, group, config, configured, stop), fileExecutor));
      }
      CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).join();
      var outcomes = new ArrayList<FileOutcome>();
      for (var future : pending) {
        requests += future.join().requests();
        outcomes.addAll(future.join().files());
      }
      outcomes.sort(Comparator.comparingInt(outcome -> files.indexOf(outcome.file()))); // the order of the diff
      reports = outcomes.stream().map(FileOutcome::report).toList();
      var all = new ArrayList<Finding>();
      outcomes.forEach(outcome -> all.addAll(outcome.found()));
      rules.reviewChange(files, config).forEach(draft -> all.add(finding(draft, ScoringMode.RULES)));
      checkWanted(job);
      mark = next(timings, stage, mark);

      stage = "persistence";
      var readByAi = new HashSet<String>();
      reports.stream().filter(file -> file.engine() == ScoringMode.LLM).forEach(file -> readByAi.add(file.path()));
      var result = FindingHistory.compare(previousFindings(job), all, wanted, readByAi);
      fixed = result.fixed();
      result.findings().forEach(finding -> finding.reviewJob = job);
      job.riskScore = scorer.score(result.findings().stream().map(finding -> finding.severity).toList());
      var trace = new ReviewTrace(configured, eligible, reports, timings, requests, fixed);
      job.scoringMode = trace.coverage().mode();
      // An interrupted attempt may already have saved its findings.
      if (resumed) findings.deleteAll(findings.findByReviewJobOrderBySeverityAscIdAsc(job));
      findings.saveAll(result.findings());
      mark = next(timings, stage, mark);

      stage = "post";
      job.githubReviewId = post(job, resumed, new ReviewReport(job.riskScore, result.findings(), trace, files,
          config.problems(), link(job), props.review().maxComments()));
      next(timings, stage, mark);
      job.status = JobStatus.DONE;
    } catch (NotWanted reason) {
      job.status = JobStatus.REPLACED;
      job.errorMessage = reason.getMessage();
    } catch (Exception ex) {
      next(timings, stage, mark);
      job.status = JobStatus.FAILED;
      Throwable error = ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
      job.errorMessage = explain(stage, error);
      log.error("review_failed job={} stage={} exception={}", jobId, stage, error.getClass().getSimpleName());
    }
    job.finishedAt = Instant.now();
    timings.put("total", millisSince(started));
    job.trace = new ReviewTrace(configured, eligible, reports, timings, requests, fixed);
    job.files = reports.size();
    job.aiFiles = job.trace.coverage().llmFiles();
    jobs.save(job);
    log.info("review_finished job={} status={} mode={} coverage={} timingsMs={}",
        jobId, job.status, job.scoringMode, job.trace.coverage(), timings);
    if (job.status == JobStatus.DONE) indexer.refresh(job.pullRequest.repository.id); // never delays a review
  }

  // ---- reading the files

  private GroupOutcome reviewGroup(long jobId, int number, RepositoryRecord repo, List<FileDiff> files,
                                   PrAgentConfig config, boolean configured, Supplier<String> stop) {
    long start = System.nanoTime();
    if (!configured) return new GroupOutcome(files.stream().map(file -> byRules(file, config, start, null, null)).toList(), 0);

    var answer = llm.review(jobId, number, new Request(repo.fullName, files, config.guidelines(), context(repo, files, config, jobId)), stop);
    if (answer.unreadable() && files.size() > 1) {
      // One odd file should not cost the others their review.
      int half = files.size() / 2;
      var first = reviewGroup(jobId, number, repo, files.subList(0, half), config, true, stop);
      var second = reviewGroup(jobId, number, repo, files.subList(half, files.size()), config, true, stop);
      var both = new ArrayList<>(first.files());
      both.addAll(second.files());
      return new GroupOutcome(both, answer.attempts() + first.requests() + second.requests());
    }
    var outcomes = new ArrayList<FileOutcome>();
    for (int i = 0; i < files.size(); i++) {
      var file = files.get(i);
      if (!answer.valid()) {
        outcomes.add(byRules(file, config, start, answer, number));
        continue;
      }
      var found = new ArrayList<Finding>();
      RulesEngine.apply(answer.drafts().get(i), config).forEach(draft -> found.add(finding(draft, ScoringMode.LLM)));
      // Secrets are too important to depend on an AI noticing them.
      for (var draft : rules.secrets(file, config))
        if (found.stream().noneMatch(f -> Objects.equals(f.line, draft.line()) && f.category == draft.category()))
          found.add(finding(draft, ScoringMode.RULES));
      outcomes.add(new FileOutcome(file, found, new ReviewTrace.FileResult(file.path(), ScoringMode.LLM, answer.attempts(),
          millisSince(start), answer.providerMs(), null, null, number, answer.reader())));
    }
    return new GroupOutcome(outcomes, answer.attempts());
  }

  private FileOutcome byRules(FileDiff file, PrAgentConfig config, long start, LlmReviewer.Answer answer, Integer group) {
    var found = rules.reviewFile(file, config).stream().map(draft -> finding(draft, ScoringMode.RULES)).toList();
    return new FileOutcome(file, found, new ReviewTrace.FileResult(file.path(), ScoringMode.RULES,
        answer == null ? 0 : answer.attempts(), millisSince(start), answer == null ? 0 : answer.providerMs(),
        answer == null ? null : answer.httpStatus(), answer == null ? null : answer.failure(), group,
        answer == null ? null : answer.reader()));
  }

  /** Files that fit into one AI request. Neighbours stay together, because they often belong together. */
  private List<List<FileDiff>> groups(List<FileDiff> files) {
    var groups = new ArrayList<List<FileDiff>>();
    int size = 0;
    for (var file : files) {
      int length = Math.min(file.patch().length(), props.review().maxFileChars());
      if (groups.isEmpty() || groups.getLast().size() >= props.review().maxGroupFiles() || size + length > props.review().maxGroupChars()) {
        groups.add(new ArrayList<>());
        size = 0;
      }
      groups.getLast().add(file);
      size += length;
    }
    return groups;
  }

  /** When there are too many files: code first, then tests, then everything else. */
  private List<FileDiff> mostImportant(List<FileDiff> files) {
    int limit = props.review().maxFiles();
    if (files.size() <= limit) return files;
    var chosen = new HashSet<>(files.stream().sorted(Comparator.comparingInt((FileDiff file) ->
        !file.isCode() ? 2 : file.isTest() ? 1 : 0)).limit(limit).toList());
    return files.stream().filter(chosen::contains).toList();
  }

  private String context(RepositoryRecord repo, List<FileDiff> files, PrAgentConfig config, long jobId) {
    if (!config.learnFromRepo()) return "";
    try {
      return patterns.contextFor(repo, files.stream().map(FileDiff::path).toList());
    } catch (RuntimeException ex) {
      log.warn("context_failed job={} exception={}", jobId, ex.getClass().getSimpleName());
      return "";
    }
  }

  // ---- is the result still wanted?

  private void checkWanted(ReviewJob job) {
    String reason = notWanted(job);
    if (reason != null) throw new NotWanted(reason);
  }

  private String notWanted(ReviewJob job) {
    if (jobs.existsByPullRequestAndIdGreaterThan(job.pullRequest, job.id)) return "A newer push took its place";
    var state = pullRequests.stateOf(job.pullRequest.id);
    return state == null || state == PullRequestState.OPEN ? null
        : state == PullRequestState.MERGED ? "The pull request was merged first" : "The pull request was closed first";
  }

  private Supplier<String> stopSign(ReviewJob job) {
    long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(props.review().maxAiMinutes());
    return () -> System.nanoTime() > end ? "TIME_LIMIT" : notWanted(job) != null ? "NOT_WANTED" : null;
  }

  // ---- keeping and posting

  private List<Finding> previousFindings(ReviewJob job) {
    return jobs.findFirstByPullRequestAndStatusAndIdLessThanOrderByIdDesc(job.pullRequest, JobStatus.DONE, job.id)
        .map(findings::findByReviewJobOrderBySeverityAscIdAsc).orElse(List.of());
  }

  private Long post(ReviewJob job, boolean resumed, ReviewReport report) throws Exception {
    var pr = job.pullRequest;
    long inst = pr.repository.installation.githubInstallationId;
    String repo = pr.repository.fullName;
    // A review that went out just before an interruption or a timeout must not go out twice.
    String marker = "<!-- pr-review-agent job " + job.id + " -->";
    Long posted = resumed ? gh.findReview(inst, repo, pr.githubPrNumber, marker) : null;
    if (posted != null) return posted;
    try {
      return gh.postReview(inst, repo, pr.githubPrNumber, job.headSha, report.body(true) + "\n\n" + marker, report.comments());
    } catch (RestClientResponseException | ResourceAccessException ex) {
      boolean refused = ex instanceof RestClientResponseException answer && answer.getStatusCode().value() == 422;
      boolean unclear = ex instanceof ResourceAccessException
          || ex instanceof RestClientResponseException answer && answer.getStatusCode().is5xxServerError();
      if (!refused && !unclear) throw ex;
      log.warn("post_without_comments job={} exception={}", job.id, ex.getClass().getSimpleName());
      if (unclear) posted = gh.findReview(inst, repo, pr.githubPrNumber, marker);
      return posted != null ? posted
          : gh.postReview(inst, repo, pr.githubPrNumber, job.headSha, report.body(false) + "\n\n" + marker, List.of());
    }
  }

  private void remember(RepositoryRecord repo, String configText) {
    String text = configText == null || configText.length() <= 10_000 ? configText : configText.substring(0, 10_000);
    if (Objects.equals(text, repo.configText)) return;
    repo.configText = text;
    repositories.rememberConfig(repo.id, text);
  }

  private String link(ReviewJob job) {
    String site = props.oauth() == null ? null : props.oauth().frontendUrl();
    return site == null || site.isBlank() ? null : site.replaceFirst("/+$", "") + "/#/reviews/" + job.id;
  }

  /** For people. The log has the exception, and neither has the text of an answer. */
  private static String explain(String stage, Throwable error) {
    int status = error instanceof RestClientResponseException answer ? answer.getStatusCode().value() : 0;
    String step = switch (stage) {
      case "config" -> "GitHub did not let us in";
      case "diff" -> "The changes could not be read from GitHub";
      case "analysis" -> "Reading the files failed";
      case "persistence" -> "The findings could not be saved";
      default -> "GitHub did not accept the review";
    };
    return step + (status > 0 ? " (error " + status + ")" : " (" + error.getClass().getSimpleName() + ")");
  }

  private static Finding finding(FindingDraft draft, ScoringMode engine) {
    var finding = new Finding();
    finding.filePath = draft.filePath();
    finding.line = draft.line();
    finding.severity = draft.severity();
    finding.category = draft.category();
    finding.message = draft.message().length() <= 4000 ? draft.message() : draft.message().substring(0, 4000);
    finding.suggestedFix = draft.suggestedFix() == null || draft.suggestedFix().length() > 4000 ? null : draft.suggestedFix();
    finding.engine = engine;
    return finding;
  }

  private static long next(Map<String, Long> timings, String stage, long mark) {
    timings.put(stage, millisSince(mark));
    return System.nanoTime();
  }

  private static long millisSince(long start) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start); }
}
