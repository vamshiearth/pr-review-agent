package com.vamshi.pragent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.config.ClaudeProperties;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.review.FindingDraft;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

/**
 * Asks Claude through the Messages API. The answer follows a JSON schema, so it can't come back as prose.
 * One HTTP attempt: LlmReviewer owns the retries.
 */
@Component
@Order(1)
public class ClaudeAdapter implements LlmAdapter {
  private static final String VERSION = "2026-10-21";
  /** Room for Claude to think as well as to answer. */
  private static final int MAX_TOKENS = 16_000;
  private static final Map<String, Object> SCHEMA = object(Map.of("findings", Map.of("type", "array", "items", object(Map.of(
      "file", Map.of("type", "integer"),
      "line", Map.of("type", List.of("integer", "null")),
      "severity", Map.of("type", "string", "enum", List.of("BLOCKER", "WARNING", "NIT")),
      "category", Map.of("type", "string", "enum",
          List.of("CORRECTNESS", "NULL_SAFETY", "N_PLUS_ONE", "TRANSACTION", "SECURITY", "STYLE", "PERFORMANCE")),
      "message", Map.of("type", "string"),
      "suggestedFix", Map.of("type", List.of("string", "null")))))));

  private final ClaudeProperties claude;
  private final int maxFileChars;
  private final RestClient http;

  public ClaudeAdapter(ClaudeProperties claude, AppProperties props) {
    this.claude = claude;
    this.maxFileChars = props.review().maxFileChars();
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(240));
    this.http = RestClient.builder().requestFactory(factory).build();
  }

  public boolean isConfigured() { return claude.configured(); }

  public String model() { return claude.model(); }

  public String name() { return "Claude"; }

  public List<List<FindingDraft>> review(Request request) {
    var body = Map.of("model", claude.model(), "max_tokens", MAX_TOKENS,
        "system", Prompt.TASK + "\n\nReturn an empty list when there is nothing to report.",
        "messages", List.of(Map.of("role", "user", "content", Prompt.data(request, maxFileChars))),
        "output_config", Map.of("format", Map.of("type", "json_schema", "schema", SCHEMA)));
    String response = http.post().uri(claude.baseUrl().replaceFirst("/+$", "") + "/v1/messages")
        .headers(headers -> { headers.setBearerAuth(claude.apiKey()); headers.set("anthropic-version", VERSION); })
        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
        .body(body).retrieve().body(String.class);
    return parse(request.files(), response);
  }

  /** Anything but a finished answer is none: a refusal, one that was cut off, or one that missed the schema. */
  List<List<FindingDraft>> parse(List<FileDiff> files, String response) {
    JsonNode message = Prompt.json(response);
    if (!"end_turn".equals(message.path("stop_reason").textValue())) throw new InvalidModelResponse();
    var text = new StringBuilder();
    for (JsonNode block : message.path("content")) if ("text".equals(block.path("type").textValue())) text.append(block.path("text").asText());
    return Prompt.findings(files, Prompt.json(text.toString()).path("findings"));
  }

  private static Map<String, Object> object(Map<String, Object> properties) {
    return Map.of("type", "object", "properties", properties, "required", properties.keySet().stream().sorted().toList(),
        "additionalProperties", false);
  }
}
