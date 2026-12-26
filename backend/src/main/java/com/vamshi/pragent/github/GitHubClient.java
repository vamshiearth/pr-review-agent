package com.vamshi.pragent.github;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.domain.Enums.PullRequestState;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** All GitHub REST calls of the app, each with the token of the installation it is for. */
@Component
public class GitHubClient {
  private static final String REPO = "/repos/{owner}/{name}";
  private static final int MAX_FILE_PAGES = 5;
  /** A stuck connection must fail the review soon, not hold a review thread. */
  static final JdkClientHttpRequestFactory FACTORY = factory();

  private final AppProperties props;
  private final GitHubAppAuth auth;

  public GitHubClient(AppProperties props, GitHubAppAuth auth) {
    this.props = props;
    this.auth = auth;
  }

  private static JdkClientHttpRequestFactory factory() {
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(30));
    return factory;
  }

  public static ClientHttpRequestFactory requests() { return FACTORY; }

  private RestClient client(long installationId) throws Exception {
    return RestClient.builder().baseUrl(props.github().apiBase()).requestFactory(FACTORY)
        .defaultHeader("Authorization", "Bearer " + auth.installationToken(installationId))
        .defaultHeader("Accept", "application/vnd.github+json").build();
  }

  /** The values for a template that starts with {@link #REPO}. Spring encodes each of them. */
  private static Object[] values(String repo, Object... more) {
    int slash = repo.indexOf('/');
    var all = new ArrayList<Object>(List.of(repo.substring(0, slash), repo.substring(slash + 1)));
    all.addAll(Arrays.asList(more));
    return all.toArray();
  }

  /** One changed file, with the part of the diff that GitHub shows for it. */
  /** @param isPrivate true unless GitHub says that everybody may see the repository */
  public record PullRequest(PullRequestState state, boolean isPrivate) {}

  /** How a pull request is doing now, or null when it is gone. */
  public PullRequest pullRequest(long installation, String repo, int number) throws Exception {
    try {
      Map<?, ?> pr = client(installation).get().uri(REPO + "/pulls/{number}", values(repo, number)).retrieve().body(Map.class);
      if (pr == null) return null;
      var state = !"closed".equals(pr.get("state")) ? PullRequestState.OPEN
          : pr.get("merged_at") != null ? PullRequestState.MERGED : PullRequestState.CLOSED;
      boolean isPublic = pr.get("base") instanceof Map<?, ?> base && base.get("repo") instanceof Map<?, ?> into
          && Boolean.FALSE.equals(into.get("private"));
      return new PullRequest(state, !isPublic);
    } catch (HttpClientErrorException.NotFound ex) {
      return null;
    }
  }

  public record ChangedFile(String path, String status, String patch) {}

  public String fetchDiff(long installation, String repo, int number) throws Exception {
    var http = client(installation);
    try {
      return http.get().uri(REPO + "/pulls/{number}", values(repo, number))
          .header("Accept", "application/vnd.github.diff").retrieve().body(String.class);
    } catch (RestClientResponseException ex) {
      // GitHub has a size limit for the whole diff, but still lists the files one by one.
      int status = ex.getStatusCode().value();
      if (status != HttpStatus.NOT_ACCEPTABLE.value() && status != HttpStatus.UNPROCESSABLE_ENTITY.value()) throw ex;
    }
    var diff = new StringBuilder();
    for (var file : pullRequestFiles(http, repo, number))
      diff.append("diff --git a/").append(file.path()).append(" b/").append(file.path())
          .append("\n+++ b/").append(file.path()).append('\n').append(file.patch()).append('\n');
    return diff.toString();
  }

  public List<ChangedFile> pullRequestFiles(long installation, String repo, int number) throws Exception {
    return pullRequestFiles(client(installation), repo, number);
  }

  private static List<ChangedFile> pullRequestFiles(RestClient http, String repo, int number) {
    var out = new ArrayList<ChangedFile>();
    for (int page = 1; page <= MAX_FILE_PAGES; page++) {
      List<?> files = http.get().uri(REPO + "/pulls/{number}/files?per_page=100&page={page}", values(repo, number, page))
          .retrieve().body(List.class);
      if (files == null) break;
      out.addAll(changedFiles(files));
      if (files.size() < 100) break;
    }
    return out;
  }

  /** What a commit changed compared with the branch it goes into. Works for commits of the past, too. */
  public List<ChangedFile> compare(long installation, String repo, String base, String head) throws Exception {
    Map<?, ?> answer = client(installation).get().uri(REPO + "/compare/{base}...{head}", values(repo, base, head))
        .retrieve().body(Map.class);
    return answer != null && answer.get("files") instanceof List<?> files ? changedFiles(files) : List.of();
  }

  private static List<ChangedFile> changedFiles(List<?> files) {
    var out = new ArrayList<ChangedFile>();
    for (Object item : files)
      if (item instanceof Map<?, ?> file && file.get("patch") instanceof String patch)
        out.add(new ChangedFile(String.valueOf(file.get("filename")), String.valueOf(file.get("status")), patch));
    return out;
  }

  /** The text of a file, or null when it does not exist. */
  public String fetchFileContent(long installation, String repo, String path, String ref) throws Exception {
    try {
      Map<?, ?> file = client(installation).get()
          .uri(uri -> uri.path("/repos/" + repo + "/contents/" + path).queryParam("ref", "{ref}").build(ref))
          .retrieve().body(Map.class);
      return file != null && file.get("content") instanceof String content
          ? new String(Base64.getMimeDecoder().decode(content), StandardCharsets.UTF_8) : null;
    } catch (HttpClientErrorException.NotFound ex) {
      return null;
    }
  }

  public List<String> listFiles(long installation, String repo, String ref) throws Exception {
    Map<?, ?> answer = client(installation).get().uri(REPO + "/git/trees/{ref}?recursive=1", values(repo, ref))
        .retrieve().body(Map.class);
    if (answer == null || !(answer.get("tree") instanceof List<?> tree)) return List.of();
    return tree.stream().filter(item -> item instanceof Map<?, ?> file && "blob".equals(file.get("type")))
        .map(item -> String.valueOf(((Map<?, ?>) item).get("path"))).toList();
  }

  /** The id of the review on this pull request whose text contains the marker, or null. */
  public Long findReview(long installation, String repo, int number, String marker) throws Exception {
    var http = client(installation);
    for (int page = 1; ; page++) {
      List<?> reviews = http.get().uri(REPO + "/pulls/{number}/reviews?per_page=100&page={page}", values(repo, number, page))
          .retrieve().body(List.class);
      if (reviews == null) return null;
      for (Object item : reviews)
        if (item instanceof Map<?, ?> review && review.get("body") instanceof String text && text.contains(marker))
          return ((Number) review.get("id")).longValue();
      if (reviews.size() < 100) return null;
    }
  }

  /** Posts one review with its comments and returns its id. */
  public Long postReview(long installation, String repo, int number, String headSha, String text,
                         List<Map<String, Object>> comments) throws Exception {
    var body = new HashMap<String, Object>(Map.of("commit_id", headSha, "body", text, "event", "COMMENT"));
    if (!comments.isEmpty()) body.put("comments", comments);
    Map<?, ?> review = client(installation).post().uri(REPO + "/pulls/{number}/reviews", values(repo, number))
        .body(body).retrieve().body(Map.class);
    return ((Number) Objects.requireNonNull(review).get("id")).longValue();
  }
}
