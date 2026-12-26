package com.vamshi.pragent.api;

import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.domain.AppUser;
import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.repo.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Sign-in with GitHub, for the name and the picture only. The page gets a random token in the
 * address after the #, which browsers do not send to any server.
 */
@RestController
@CrossOrigin(origins = "*")
public class AuthController {
  private static final Logger log = LoggerFactory.getLogger(AuthController.class);
  private static final String STATE = "pragent_state";
  private final AppProperties props;
  private final AppUserRepository users;
  private final Sessions sessions;
  private final RestClient http = RestClient.builder().requestFactory(GitHubClient.requests()).build();

  public AuthController(AppProperties props, AppUserRepository users, Sessions sessions) {
    this.props = props;
    this.users = users;
    this.sessions = sessions;
  }

  @GetMapping("/auth/github")
  public ResponseEntity<?> start() {
    var oauth = props.oauth();
    if (oauth == null || !oauth.configured()) {
      return oauth == null || oauth.frontendUrl() == null
          ? ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", "Sign-in is not set up on this server"))
          : backToTheSite("auth-error=off", null);
    }
    // Only a sign-in that began in this browser may end in it. Otherwise a link could sign someone in as another person.
    String state = Sessions.random();
    var address = UriComponentsBuilder.fromHttpUrl("https://github.com/login/oauth/authorize")
        .queryParam("client_id", "{id}").queryParam("scope", "read:user").queryParam("state", "{state}")
        .queryParam("redirect_uri", "{back}").encode().buildAndExpand(oauth.clientId(), state, oauth.apiBase() + "/auth/callback").toUri();
    return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.SET_COOKIE, cookie(state, Duration.ofMinutes(10)))
        .location(address).build();
  }

  @GetMapping("/auth/callback")
  public ResponseEntity<?> finish(@RequestParam(required = false) String code, @RequestParam(required = false) String state,
                                  @CookieValue(name = STATE, required = false) String expected) {
    if (code == null) return backToTheSite("auth-error=cancelled", "");
    if (state == null || expected == null || !MessageDigest.isEqual(state.getBytes(), expected.getBytes()))
      return backToTheSite("auth-error=expired", "");
    try {
      var oauth = props.oauth();
      Map<?, ?> answer = http.post().uri("https://github.com/login/oauth/access_token").header("Accept", "application/json")
          .body(Map.of("client_id", oauth.clientId(), "client_secret", oauth.clientSecret(), "code", code))
          .retrieve().body(Map.class);
      if (answer == null || !(answer.get("access_token") instanceof String access)) return backToTheSite("auth-error=expired", "");
      Map<?, ?> me = http.get().uri("https://api.github.com/user").header("Authorization", "Bearer " + access)
          .header("Accept", "application/vnd.github+json").retrieve().body(Map.class);
      long id = ((Number) me.get("id")).longValue();
      var user = users.findByGithubId(id).orElseGet(AppUser::new);
      user.githubId = id;
      user.login = (String) me.get("login");
      user.name = (String) me.get("name");
      user.avatarUrl = (String) me.get("avatar_url");
      user.lastLoginAt = Instant.now();
      return backToTheSite("auth=" + sessions.open(users.save(user)), "");
    } catch (RuntimeException ex) {
      log.warn("sign_in_failed exception={}", ex.getClass().getSimpleName());
      return backToTheSite("auth-error=failed", "");
    }
  }

  /** @param cookie a new value for the cookie, or null to leave it alone */
  private ResponseEntity<?> backToTheSite(String fragment, String cookie) {
    var answer = ResponseEntity.status(HttpStatus.FOUND)
        .location(URI.create(props.oauth().frontendUrl().replaceFirst("/+$", "") + "/#" + fragment));
    if (cookie != null) answer.header(HttpHeaders.SET_COOKIE, cookie(cookie, Duration.ZERO));
    return answer.build();
  }

  private String cookie(String value, Duration age) {
    return ResponseCookie.from(STATE, value).httpOnly(true).secure(props.oauth().apiBase().startsWith("https"))
        .sameSite("Lax").path("/auth").maxAge(age).build().toString();
  }

  public record Me(String login, String name, String avatarUrl) {}

  @GetMapping("/api/me")
  public ResponseEntity<Me> me(@RequestHeader(value = "Authorization", required = false) String auth) {
    return sessions.user(auth).map(user -> ResponseEntity.ok(new Me(user.login, user.name == null ? "" : user.name,
        user.avatarUrl == null ? "" : user.avatarUrl))).orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
  }

  @PostMapping("/api/auth/logout")
  public void signOut(@RequestHeader(value = "Authorization", required = false) String auth,
                      @RequestParam(defaultValue = "false") boolean everywhere) {
    if (everywhere) sessions.user(auth).ifPresent(sessions::closeAll);
    else sessions.close(auth);
  }
}
