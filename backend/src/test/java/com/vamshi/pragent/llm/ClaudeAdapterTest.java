package com.vamshi.pragent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ClaudeProperties;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.Enums.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ClaudeAdapterTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final List<FileDiff> FILES = List.of(new FileDiff("src/A.java", List.of(), "+a"), new FileDiff("src/B.java", List.of(), "+b"));
  private static final String FINDING = """
      {"findings":[{"file":2,"line":7,"severity":"BLOCKER","category":"SECURITY","message":"Anyone can read this.","suggestedFix":null}]}""";

  private static ClaudeAdapter claude(String root) {
    return new ClaudeAdapter(new ClaudeProperties("fixture-key", root, "claude-sonnet-5-6"),
        new AppProperties(null, null, new AppProperties.Review(12000, 50, 10, 30000, 6, 25), null, null));
  }

  private static String message(String reason, String text) throws IOException {
    return JSON.writeValueAsString(Map.of("type", "message", "stop_reason", reason, "content",
        List.of(Map.of("type", "thinking", "thinking", "..."), Map.of("type", "text", "text", text))));
  }

  @Test void findingsAreReadAfterTheThinking() throws IOException {
    var result = claude("http://localhost").parse(FILES, message("end_turn", FINDING));
    assertTrue(result.get(0).isEmpty());
    assertEquals("src/B.java", result.get(1).getFirst().filePath());
    assertEquals(Severity.BLOCKER, result.get(1).getFirst().severity());
    assertNull(result.get(1).getFirst().suggestedFix());
    assertEquals(List.of(List.of(), List.of()), claude("http://localhost").parse(FILES, message("end_turn", "{\"findings\":[]}")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"max_tokens", "refusal", "schema_enforcement_failed", "model_context_window_exceeded"})
  void anAnswerThatDidNotFinishIsNeverACleanFile(String reason) throws IOException {
    String answer = message(reason, "{\"findings\":[]}");
    assertThrows(InvalidModelResponse.class, () -> claude("http://localhost").parse(FILES, answer));
  }

  @Test void theRequestIsWhatTheMessagesApiExpects() throws Exception {
    var body = new AtomicReference<JsonNode>();
    var headers = new AtomicReference<Map<String, List<String>>>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/v1/messages", exchange -> {
      try (exchange) {
        body.set(JSON.readTree(exchange.getRequestBody()));
        headers.set(Map.copyOf(exchange.getRequestHeaders()));
        byte[] answer = message("end_turn", FINDING).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, answer.length);
        exchange.getResponseBody().write(answer);
      }
    });
    server.start();
    try {
      var result = claude("http://127.0.0.1:" + server.getAddress().getPort() + "/")
          .review(new LlmAdapter.Request("o/r", FILES, List.of("Money is BigDecimal"), ""));
      assertEquals(1, result.get(1).size());
    } finally {
      server.stop(0);
    }
    assertEquals(List.of("Bearer fixture-key"), headers.get().get("Authorization"));
    assertEquals(List.of("2026-10-21"), headers.get().get("Anthropic-version"));
    assertEquals("claude-sonnet-5-6", body.get().path("model").asText());
    assertTrue(body.get().path("max_tokens").asInt() > 0);
    // What Claude is told and what it has to read are kept apart.
    assertTrue(body.get().path("system").asText().startsWith("You review a pull request"));
    assertTrue(body.get().at("/messages/0/content").asText().contains("Money is BigDecimal"));
    var schema = body.get().at("/output_config/format/schema");
    assertEquals("json_schema", body.get().at("/output_config/format/type").asText());
    assertFalse(schema.path("additionalProperties").asBoolean(true));
    var finding = schema.at("/properties/findings/items");
    assertFalse(finding.path("additionalProperties").asBoolean(true));
    assertEquals(finding.path("properties").size(), finding.path("required").size());
  }
}
