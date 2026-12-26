package com.vamshi.pragent.api;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.github.GitHubClient.ChangedFile;
import com.vamshi.pragent.llm.LlmReviewer;
import com.vamshi.pragent.repo.*;
import com.vamshi.pragent.review.ReviewDispatcher;
import com.vamshi.pragent.rules.PrAgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

import static com.vamshi.pragent.repo.ReviewJobRepository.UNFINISHED;

/** Everything the dashboard shows. {@link DashboardScope} decides whose data that is. */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class DashboardController {
  private static final Logger log = LoggerFactory.getLogger(DashboardController.class);
  private static final String AUTH = "Authorization";
  private static final int CACHED_CODE = 40;

  private final InstallationRepository installations;
  private final RepositoryRecordRepository repositories;
  private final ReviewJobRepository jobs;
  private final FindingRepository findings;
  private final DashboardScope scope;
  private final GitHubClient gh;
  private final DiffParser diff;
  private final LlmReviewer llm;
  private final ReviewDispatcher dispatcher;
  private final AppProperties props;
  /** Code is fetched from GitHub when someone looks at it, and only kept in memory for a while. */
  private final Map<Long, List<ChangedFile>> code = Collections.synchronizedMap(new LinkedHashMap<>(16, .75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Long, List<ChangedFile>> eldest) { return size() > CACHED_CODE; }
  });

  public DashboardController(InstallationRepository installations, RepositoryRecordRepository repositories,
                             ReviewJobRepository jobs, FindingRepository findings, DashboardScope scope, GitHubClient gh,
                             DiffParser diff, LlmReviewer llm, ReviewDispatcher dispatcher, AppProperties props) {
    this.installations = installations;
    this.repositories = repositories;
    this.jobs = jobs;
    this.findings = findings;
    this.scope = scope;
    this.gh = gh;
    this.diff = diff;
    this.llm = llm;
    this.dispatcher = dispatcher;
    this.props = props;
  }

  // ---- the service

  @GetMapping("/health")
  public Map<String, String> health() { return Map.of("status", "ok", "service", "pr-review-agent"); }

  public record Ai(boolean on, String name, String model, long restingSeconds) {}

  /**
   * @param signInAt where signing in starts. GitHub sends people back to the address of this server, and the cookie that
   *                 proves it was them has to be there already, so it can't start at an address that only forwards to it.
   */
  public record Status(Ai ai, long waiting, boolean signIn, String signInAt, String installUrl, String example) {}

  @GetMapping("/status")
  public Status status() {
    boolean on = llm.isConfigured(), signIn = props.oauth() != null && props.oauth().configured();
    return new Status(new Ai(on, on ? llm.name() : null, on ? llm.model() : null, on ? llm.restingMs() / 1000 : 0), jobs.countByStatusIn(UNFINISHED),
        signIn, signIn ? props.oauth().apiBase().replaceFirst("/+$", "") + "/auth/github" : null, props.github().installUrl(), scope.owner());
  }

  // ---- reviews

  public record Counts(long blockers, long warnings, long nits) {
    static Counts of(Map<Severity, Long> counts) {
      return new Counts(counts.getOrDefault(Severity.BLOCKER, 0L), counts.getOrDefault(Severity.WARNING, 0L),
          counts.getOrDefault(Severity.NIT, 0L));
    }
  }

  public record ReviewSummary(ReviewRow review, Counts counts) {}

  @GetMapping("/reviews")
  public List<ReviewSummary> reviews(@RequestHeader(value = AUTH, required = false) String auth,
                                     @RequestParam(defaultValue = "") String repo, @RequestParam(defaultValue = "") String q,
                                     @RequestParam(required = false) Severity severity, @RequestParam(required = false) List<JobStatus> status,
                                     @RequestParam(defaultValue = "true") boolean latest, @RequestParam(required = false) Long before,
                                     @RequestParam(defaultValue = "50") int limit) {
    var viewer = scope.viewer(auth);
    if (viewer.installations().isEmpty()) return List.of();
    return withCounts(jobs.search(viewer.ids(), viewer.signedIn(), before == null ? Long.MAX_VALUE : before,
        status == null || status.isEmpty() ? EnumSet.allOf(JobStatus.class) : status, repo.strip(), q.strip().toLowerCase(Locale.ROOT),
        latest, severity == null, severity == null ? Severity.BLOCKER : severity, PageRequest.of(0, Math.clamp(limit, 1, 100))));
  }

  private List<ReviewSummary> withCounts(List<ReviewRow> rows) {
    if (rows.isEmpty()) return List.of();
    var counts = new HashMap<Long, Map<Severity, Long>>();
    findings.countBySeverity(rows.stream().map(ReviewRow::id).toList())
        .forEach(row -> counts.computeIfAbsent(row.review(), id -> new EnumMap<>(Severity.class)).put(row.severity(), row.count()));
    return rows.stream().map(row -> new ReviewSummary(row, Counts.of(counts.getOrDefault(row.id(), Map.of())))).toList();
  }

  public record FindingDto(Long id, String filePath, Integer line, Severity severity, Category category, String message,
                           String suggestedFix, ScoringMode engine, boolean carried) {
    static FindingDto of(Finding f) {
      return new FindingDto(f.id, f.filePath, f.line, f.severity, f.category, f.message, f.suggestedFix, f.engine, f.carried);
    }
  }

  public record ReviewDetail(ReviewRow review, Counts counts, List<FindingDto> findings, ReviewTrace.Coverage coverage,
                             ReviewTrace trace, List<ReviewRow> history, List<String> configProblems, boolean canRerun) {}

  @GetMapping("/reviews/{id}")
  public ReviewDetail review(@PathVariable Long id, @RequestHeader(value = AUTH, required = false) String auth) {
    var viewer = scope.viewer(auth);
    var job = visible(id, viewer);
    var history = jobs.history(job.pullRequest);
    var found = findings.findByReviewJobOrderBySeverityAscIdAsc(job).stream().map(FindingDto::of).toList();
    var counts = found.stream().collect(Collectors.groupingBy(FindingDto::severity, Collectors.counting()));
    return new ReviewDetail(history.stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow(), Counts.of(counts), found,
        job.trace == null ? null : job.trace.coverage(), job.trace, history,
        PrAgentConfig.parse(job.pullRequest.repository.configText).problems(), viewer.signedIn() && canRerun(job));
  }

  public record Code(String path, String status, String patch) {}

  @GetMapping("/reviews/{id}/code")
  public List<Code> code(@PathVariable Long id, @RequestHeader(value = AUTH, required = false) String auth) {
    var job = visible(id, scope.viewer(auth));
    var files = code.get(id);
    if (files == null) {
      var pr = job.pullRequest;
      long installation = pr.repository.installation.githubInstallationId;
      try {
        // After a merge there is nothing left to compare, but GitHub still knows the files of the pull request.
        files = Objects.equals(job.headSha, pr.headSha)
            ? gh.pullRequestFiles(installation, pr.repository.fullName, pr.githubPrNumber)
            : gh.compare(installation, pr.repository.fullName, pr.baseBranch, job.headSha);
      } catch (Exception ex) {
        log.warn("code_unavailable job={} exception={}", id, ex.getClass().getSimpleName());
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub did not give us the code");
      }
      files = files.stream().filter(file -> diff.isReviewable(file.path())).toList();
      code.put(id, files);
    }
    return files.stream().map(file -> new Code(file.path(), file.status(), file.patch())).toList();
  }

  public record Started(Long id) {}

  @PostMapping("/reviews/{id}/rerun")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Started rerun(@PathVariable Long id, @RequestHeader(value = AUTH, required = false) String auth) {
    var viewer = scope.viewer(auth);
    if (!viewer.signedIn()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to run a review again");
    var pr = visible(id, viewer).pullRequest;
    var running = jobs.findFirstByPullRequestAndStatusInOrderByIdDesc(pr, UNFINISHED);
    if (running.isPresent()) return new Started(running.get().id);
    if (pr.state != PullRequestState.OPEN) throw new ResponseStatusException(HttpStatus.CONFLICT, "This pull request is closed");
    if (pr.repository.installation.suspended) throw new ResponseStatusException(HttpStatus.CONFLICT, "The app is suspended for this account");
    var job = new ReviewJob();
    job.pullRequest = pr;
    job.headSha = pr.headSha;
    jobs.save(job);
    dispatcher.dispatch(job.id);
    return new Started(job.id);
  }

  private static boolean canRerun(ReviewJob job) {
    return job.pullRequest.state == PullRequestState.OPEN && !job.pullRequest.repository.installation.suspended;
  }

  private ReviewJob visible(Long id, DashboardScope.Viewer viewer) {
    return jobs.findById(id).filter(job -> job.pullRequest != null && viewer.sees(job.pullRequest.repository))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such review, or you can't see it"));
  }

  // ---- repositories

  public record RepositoryDto(Long id, String name, boolean isPrivate, String account, String defaultBranch, String config,
                              List<String> configProblems, long reviews, long openPullRequests, Instant lastReviewAt,
                              Integer lastRisk, Counts open) {}

  @GetMapping("/repositories")
  public List<RepositoryDto> repositories(@RequestHeader(value = AUTH, required = false) String auth) {
    var viewer = scope.viewer(auth);
    if (viewer.installations().isEmpty()) return List.of();
    var all = jobs.search(viewer.ids(), viewer.signedIn(), Long.MAX_VALUE, EnumSet.allOf(JobStatus.class), "", "", false, true,
        Severity.BLOCKER, PageRequest.of(0, 2000)).stream().collect(Collectors.groupingBy(ReviewRow::repo));
    return repositories.visible(viewer.ids(), viewer.signedIn()).stream().map(repo -> {
      var rows = all.getOrDefault(repo.fullName, List.of());
      var done = rows.stream().filter(row -> row.status() == JobStatus.DONE).toList();
      // What is open now: the newest finished review of each pull request that is still open.
      var newest = done.stream().filter(row -> row.state() == PullRequestState.OPEN)
          .collect(Collectors.toMap(ReviewRow::number, row -> row, (a, b) -> a.id() > b.id() ? a : b)).values();
      var counts = new EnumMap<Severity, Long>(Severity.class);
      if (!newest.isEmpty()) findings.countBySeverity(newest.stream().map(ReviewRow::id).toList())
          .forEach(count -> counts.merge(count.severity(), count.count(), Long::sum));
      return new RepositoryDto(repo.id, repo.fullName, repo.isPrivate, repo.installation.accountLogin, repo.defaultBranch,
          repo.configText, PrAgentConfig.parse(repo.configText).problems(), done.size(),
          rows.stream().filter(row -> row.state() == PullRequestState.OPEN).map(ReviewRow::number).distinct().count(),
          done.isEmpty() ? null : done.getFirst().createdAt(), done.isEmpty() ? null : done.getFirst().risk(), Counts.of(counts));
    }).toList();
  }

  @GetMapping("/installations")
  public List<Map<String, Object>> installations(@RequestHeader(value = AUTH, required = false) String auth) {
    var viewer = scope.viewer(auth);
    if (viewer.installations().isEmpty()) return List.of();
    var repos = repositories.visible(viewer.ids(), viewer.signedIn()).stream()
        .collect(Collectors.groupingBy(repo -> repo.installation.id, Collectors.mapping(repo -> repo.fullName, Collectors.toList())));
    return viewer.installations().stream().map(installation -> Map.<String, Object>of("id", installation.id,
        "accountLogin", installation.accountLogin, "suspended", installation.suspended,
        "repos", repos.getOrDefault(installation.id, List.of()))).toList();
  }

  // ---- insights

  public record Point(Long id, String repo, Integer number, Instant at, Integer risk, Integer files, Integer aiFiles, long seconds) {}

  public record Insights(int days, List<Point> reviews, List<FindingRepository.CategoryCount> categories) {}

  @GetMapping("/insights")
  public Insights insights(@RequestHeader(value = AUTH, required = false) String auth, @RequestParam(defaultValue = "30") int days) {
    int range = Math.clamp(days, 1, 365);
    var viewer = scope.viewer(auth);
    if (viewer.installations().isEmpty()) return new Insights(range, List.of(), List.of());
    var rows = jobs.doneSince(viewer.ids(), viewer.signedIn(), Instant.now().minus(Duration.ofDays(range)), PageRequest.of(0, 1000));
    var points = rows.stream().map(row -> new Point(row.id(), row.repo(), row.number(), row.createdAt(), row.risk(), row.files(),
        row.aiFiles(), row.startedAt() == null || row.finishedAt() == null ? 0
            : Duration.between(row.startedAt(), row.finishedAt()).toSeconds())).toList();
    return new Insights(range, points, rows.isEmpty() ? List.of() : findings.countByCategory(rows.stream().map(ReviewRow::id).toList()));
  }
}
