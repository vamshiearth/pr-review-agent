package com.vamshi.pragent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.vamshi.pragent.config.AppProperties;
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
 * Asks Gemini, or anybody else who speaks the same protocol. It is the backup when Claude is configured too.
 * One HTTP attempt: LlmReviewer owns the retries.
 */
@Component
@Order(2)
public class OpenAiCompatibleAdapter implements LlmAdapter {
  private static final String FORMAT = """


      Answer with a JSON array only, or [] when there is nothing to report. One object per problem:
      {"file": 1, "line": 12, "severity": "...", "category": "...", "message": "...", "suggestedFix": "..." or null}

      ----------
      """;
  private final AppProperties props;
  private final RestClient http;

  public OpenAiCompatibleAdapter(AppProperties props) {
    this.props = props;
    var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(150));
    this.http = RestClient.builder().requestFactory(factory).build();
  }

  public boolean isConfigured() { return props.llm() != null && props.llm().configured(); }

  public String model() { return props.llm().model(); }

  public String name() { return model() != null && model().contains("gemini") ? "Gemini" : "AI"; }

  static String buildPrompt(Request request, int maxFileChars) { return Prompt.TASK + FORMAT + Prompt.data(request, maxFileChars); }

  public List<List<FindingDraft>> review(Request request) {
    var body = Map.of("model", props.llm().model(), "temperature", 0.1,
        "messages", List.of(Map.of("role", "user", "content", buildPrompt(request, props.review().maxFileChars()))));
    String response = http.post().uri(props.llm().baseUrl().replaceFirst("/+$", "") + "/chat/completions")
        .headers(h -> h.setBearerAuth(props.llm().apiKey()))
        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
        .body(body).retrieve().body(String.class);
    return parse(request.files(), response);
  }

  List<List<FindingDraft>> parse(List<FileDiff> files, String response) {
    JsonNode choice = Prompt.json(response).path("choices").path(0);
    String reason = choice.path("finish_reason").asText("stop");
    JsonNode content = choice.path("message").path("content");
    if (!"stop".equalsIgnoreCase(reason) || !content.isTextual()) throw new InvalidModelResponse();
    String text = content.textValue().strip();
    if (text.startsWith("```") && text.endsWith("```") && text.length() >= 6)
      text = text.substring(3, text.length() - 3).replaceFirst("(?i)^json\\s*", "").strip();
    return Prompt.findings(files, Prompt.json(text));
  }
}
