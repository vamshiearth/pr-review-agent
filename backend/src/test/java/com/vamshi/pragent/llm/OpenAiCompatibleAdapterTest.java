package com.vamshi.pragent.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.Enums.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class OpenAiCompatibleAdapterTest {
  private static final ObjectMapper JSON = new ObjectMapper();

  private static OpenAiCompatibleAdapter client(String root) {
    return new OpenAiCompatibleAdapter(new AppProperties(null,
        new AppProperties.Llm("fixture-credential", root, "fixture-model"),
        new AppProperties.Review(12000, 50, 10, 30000, 6, 25), null, null));
  }

  private static final List<FileDiff> ONE = List.of(new FileDiff("a", List.of(), ""));
  private static final List<FileDiff> TWO = List.of(new FileDiff("a", List.of(), ""), new FileDiff("b", List.of(), ""));

  private static String payload(String text) throws IOException {
    return JSON.writeValueAsString(Map.of("choices",
        List.of(Map.of("message", Map.of("content", text), "finish_reason", "stop"))));
  }

  @Test void emptyArrayIsSuccessAndFencedJsonWorks() throws IOException {
    var client = client("http://localhost");
    assertEquals(List.of(List.of()), client.parse(ONE, payload("[]")));
    var result = client.parse(ONE, payload("""
        ```json
        [{"line":2,"severity":"warning","category":"style","message":"Check this"}]
        ```
        """)).getFirst();
    assertEquals(1, result.size());
    assertEquals(2, result.getFirst().line());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "{}", "[] unexpected", "wrong content [ ]", "[{]", "[{}]",
      "[{\"severity\":\"WARNING\",\"category\":\"STYLE\",\"message\":\" \"}]",
      "[{\"severity\":\"WARNING\",\"category\":\"STYLE\",\"message\":\"ok\"},{}]"})
  void invalidFindingsNeverCountAsCleanAnswers(String text) {
    assertThrows(InvalidModelResponse.class, () -> client("http://localhost").parse(ONE, payload(text)));
  }

  @Test void findingsGoToTheFileTheyNameAndAFileThatDoesNotExistIsRefused() throws IOException {
    var client = client("http://localhost");
    String finding = "{\"file\":%s,\"line\":3,\"severity\":\"NIT\",\"category\":\"MADE_UP\",\"message\":\"m\"}";
    var result = client.parse(TWO, payload("[" + finding.formatted(2) + "]"));
    assertTrue(result.get(0).isEmpty());
    assertEquals("b", result.get(1).getFirst().filePath());
    assertEquals(Category.CORRECTNESS, result.get(1).getFirst().category());
    for (String file : List.of("3", "0", "\"b\"", "null"))
      assertThrows(InvalidModelResponse.class, () -> client.parse(TWO, payload("[" + finding.formatted(file) + "]")), file);
  }

  @Test void thePromptNumbersTheLinesAndKeepsDataApart() {
    var file = FileDiff.of("src/A.java", "@@ -4,2 +4,3 @@\n class A {\n+  int added;\n-  int gone;\n }");
    var prompt = OpenAiCompatibleAdapter.buildPrompt(new LlmAdapter.Request("o/r", List.of(file), List.of("Money is BigDecimal"), ""), 12000);
    assertTrue(prompt.contains("File 1: src/A.java"));
    assertTrue(prompt.contains("   5 +  int added;"));
    assertTrue(prompt.contains("     -  int gone;"));
    assertTrue(prompt.indexOf("----------") < prompt.indexOf("Money is BigDecimal"));
    var big = new FileDiff("src/Big.java", List.of(), "+x".repeat(20000));
    var cut = OpenAiCompatibleAdapter.buildPrompt(new LlmAdapter.Request("o/r", List.of(big), List.of(), ""), 12000);
    assertTrue(cut.contains("... [truncated]"));
    assertTrue(cut.length() < 15000);
  }

  @Test void rejectsTruncatedOrMissingChoices() throws Exception {
    for (String s : List.of("{}", "{\"choices\":[]}", "{\"choices\":[{\"message\":{}}]}",
        payload("[]").replace("stop", "length"))) {
      assertThrows(InvalidModelResponse.class, () -> client("http://localhost").parse(ONE, s));
    }
  }

  @Test void realHttpClientHandles429ThenSuccessAndRedactsLogs(CapturedOutput logs) throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    AtomicInteger calls = new AtomicInteger();
    AtomicBoolean validRequest = new AtomicBoolean(true);
    server.createContext("/v1/chat/completions", exchange -> {
      try (exchange) {
        var body = JSON.readTree(exchange.getRequestBody());
        if (!exchange.getRequestMethod().equals("POST")
            || !exchange.getRequestHeaders().getFirst("Content-Type").startsWith("application/json")
            || !"Bearer fixture-credential".equals(exchange.getRequestHeaders().getFirst("Authorization"))
            || !body.path("model").asText().equals("fixture-model")
            || !body.at("/messages/0/content").asText().contains("fixture-source"))
          validRequest.set(false);
        boolean first = calls.incrementAndGet() == 1;
        byte[] response = (first ? "{\"error\":\"fixture-private-error\"}" : payload("[]"))
            .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        if (first) exchange.getResponseHeaders().add("Retry-After", "1");
        exchange.sendResponseHeaders(first ? 429 : 200, response.length);
        exchange.getResponseBody().write(response);
      }
    });
    server.start();
    try {
      var adapter = client("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
      var policy = new ProviderPolicy(1, 60000, 1, 1, 2000);
      AtomicLong time = new AtomicLong();
      var gate = new RequestGate(policy, time::get, time::addAndGet);
      var service = new LlmReviewer(adapter, policy, gate, time::addAndGet);
      var result = service.review(32, 1, new LlmAdapter.Request("repo", List.of(new FileDiff("x", List.of(), "+fixture-source")), List.of(), ""), () -> null);
      assertTrue(result.valid());
      assertTrue(validRequest.get());
      assertEquals(2, result.attempts());
      assertEquals(1000, time.get());
      assertEquals(2, calls.get());
      assertTrue(logs.getAll().contains("status=429"));
      assertTrue(logs.getAll().contains("exception=TooManyRequests"));
      assertFalse(logs.getAll().contains("fixture-private-error"));
      assertFalse(logs.getAll().contains("fixture-source"));
      assertFalse(logs.getAll().contains("fixture-credential"));
    } finally {
      server.stop(0);
    }
  }
}
