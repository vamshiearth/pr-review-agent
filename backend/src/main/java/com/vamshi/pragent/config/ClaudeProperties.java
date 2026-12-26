package com.vamshi.pragent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Claude reads every pull request when there is a key. Without one, the provider in {@link AppProperties.Llm} does. */
@ConfigurationProperties("pragent.claude")
public record ClaudeProperties(String apiKey, @DefaultValue("https://api.anthropic.com") String baseUrl,
                               @DefaultValue("claude-sonnet-5-6") String model) {
  public boolean configured() { return apiKey != null && !apiKey.isBlank(); }
}
