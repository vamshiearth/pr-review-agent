package com.vamshi.pragent.api;

import com.vamshi.pragent.domain.AppUser;
import com.vamshi.pragent.domain.UserSession;
import com.vamshi.pragent.repo.UserSessionRepository;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Who is signed in. The browser holds a random token, and the database only a hash of it. */
@Component
public class Sessions {
  private static final Duration LENGTH = Duration.ofDays(30);
  private static final SecureRandom RANDOM = new SecureRandom();
  private final UserSessionRepository sessions;

  public Sessions(UserSessionRepository sessions) { this.sessions = sessions; }

  static String random() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public String open(AppUser user) {
    String token = random();
    var session = new UserSession();
    session.tokenHash = hash(token);
    session.user = user;
    session.expiresAt = Instant.now().plus(LENGTH);
    sessions.save(session);
    return token;
  }

  public Optional<AppUser> user(String authorization) {
    return token(authorization).flatMap(token -> sessions.findById(hash(token)))
        .filter(session -> session.expiresAt.isAfter(Instant.now())).map(session -> session.user);
  }

  public void close(String authorization) {
    token(authorization).map(Sessions::hash).filter(sessions::existsById).ifPresent(sessions::deleteById);
  }

  public void closeAll(AppUser user) { sessions.deleteByUser(user); }

  private static Optional<String> token(String authorization) {
    return authorization != null && authorization.startsWith("Bearer ")
        ? Optional.of(authorization.substring(7).strip()).filter(token -> !token.isEmpty()) : Optional.empty();
  }

  public static String hash(String token) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
