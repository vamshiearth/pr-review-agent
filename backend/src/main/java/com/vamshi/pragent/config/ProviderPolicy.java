package com.vamshi.pragent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Per application instance. All review jobs share these provider limits. */
@ConfigurationProperties("pragent.provider")
public record ProviderPolicy(
    @DefaultValue("2") int maxConcurrency,
    @DefaultValue("10") int requestsPerMinute,
    @DefaultValue("2") int maxRetries,
    @DefaultValue("1000") int initialBackoffMs,
    @DefaultValue("30000") int maxBackoffMs) {

  public ProviderPolicy {
    if (maxConcurrency < 1 || maxConcurrency > 8)
      throw new IllegalArgumentException("LLM_MAX_CONCURRENCY must be 1–8");
    if (requestsPerMinute < 1 || requestsPerMinute > 60000)
      throw new IllegalArgumentException("LLM_REQUESTS_PER_MINUTE must be 1–60000");
    if (maxRetries < 0 || maxRetries > 5)
      throw new IllegalArgumentException("LLM_MAX_RETRIES must be 0–5");
    if (initialBackoffMs < 1 || maxBackoffMs < initialBackoffMs || maxBackoffMs > 60000)
      throw new IllegalArgumentException("Expected 1 <= initial backoff <= maximum backoff <= 60000 ms");
  }
}
