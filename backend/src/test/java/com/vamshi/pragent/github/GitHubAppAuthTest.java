package com.vamshi.pragent.github;

import com.sun.net.httpserver.HttpServer;
import com.vamshi.pragent.config.AppProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Installation tokens, against a local stand-in for GitHub and a key made for the test. */
class GitHubAppAuthTest {
  private final AtomicInteger requests = new AtomicInteger();
  private volatile Duration lifetime = Duration.ofHours(1);
  private HttpServer server;
  private GitHubAppAuth auth;

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/app/installations/", exchange -> {
      String installation = exchange.getRequestURI().getPath().split("/")[3];
      byte[] body = ("{\"token\":\"token-" + installation + "-" + requests.incrementAndGet()
          + "\",\"expires_at\":\"" + Instant.now().plus(lifetime) + "\"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(201, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    var generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    String key = Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
    auth = new GitHubAppAuth(new AppProperties(
        new AppProperties.Github("1", key, "secret", "http://localhost:" + server.getAddress().getPort()),
        null, null, null, null, null));
  }

  @AfterEach void stop() { server.stop(0); }

  @Test void twoInstallationsKeepTheirOwnTokens() throws Exception {
    for (int i = 0; i < 3; i++) {
      assertEquals("token-10-1", auth.installationToken(10));
      assertEquals("token-20-2", auth.installationToken(20));
    }
    assertEquals(2, requests.get());
  }

  @Test void tokenAboutToExpireIsReplaced() throws Exception {
    lifetime = Duration.ofSeconds(60);
    assertEquals("token-10-1", auth.installationToken(10));
    assertEquals("token-10-2", auth.installationToken(10));
  }
}
