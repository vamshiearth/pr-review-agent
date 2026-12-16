package com.vamshi.pragent.llm;

import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.review.FindingDraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Component
public final class LlmReviewer {
  private static final Logger log = LoggerFactory.getLogger(LlmReviewer.class);
  private final LlmAdapter adapter;
  private final ProviderPolicy policy;
  private final RequestGate gate;
  private final RequestGate.Sleeper sleeper;

  @Autowired
  public LlmReviewer(LlmAdapter adapter, ProviderPolicy policy) {
    this(adapter, policy, new RequestGate(policy), Thread::sleep);
  }

  LlmReviewer(LlmAdapter adapter, ProviderPolicy policy, RequestGate gate, RequestGate.Sleeper sleeper) {
    this.adapter = adapter;
    this.policy = policy;
    this.gate = gate;
    this.sleeper = sleeper;
  }

  public boolean isConfigured() { return adapter.isConfigured(); }

  public record Answer(List<FindingDraft> drafts, int attempts, long providerMs,
                       Integer httpStatus, String failure) {
    public boolean valid() { return failure == null; }
  }

  public Answer review(long jobId, int fileIndex, String repo, DiffParser.FileDiff file, String context) {
    int attempts = 0;
    long nanos = 0;
    Integer status = null;
    String failure = null;
    try {
      while (true) {
        if (!gate.acquire()) {
          if (failure == null) failure = "PROVIDER_COOLDOWN";
          break;
        }
        attempts++;
        long start = System.nanoTime();
        long delay;
        try {
          var drafts = List.copyOf(Objects.requireNonNull(adapter.reviewFile(repo, file, context)));
          nanos += System.nanoTime() - start;
          return new Answer(drafts, attempts, millis(nanos), null, null);
        } catch (InterruptedException ex) {
          nanos += System.nanoTime() - start;
          throw ex;
        } catch (Exception ex) {
          long elapsed = System.nanoTime() - start;
          nanos += elapsed;
          var response = ex instanceof RestClientResponseException http ? http : null;
          status = response == null ? null : response.getStatusCode().value();
          failure = ex instanceof InvalidModelResponse ? "INVALID_RESPONSE"
              : response != null ? "HTTP_ERROR"
              : ex instanceof ResourceAccessException ? "TRANSPORT_ERROR" : "CLIENT_ERROR";
          boolean transientError = ex instanceof ResourceAccessException ||
              (status != null && (status == 408 || status == 429 || status >= 500 && status < 600));
          long retryAfter = response == null ? 0 : retryAfterMs(response.getResponseHeaders(), Instant.now());
          delay = Math.max(jitter(attempts), retryAfter);
          if (status != null && (status == 429 || status == 503)) gate.pause(delay);
          boolean retry = transientError && attempts <= policy.maxRetries()
              && delay <= policy.maxBackoffMs() && !Thread.currentThread().isInterrupted();
          // Exception messages, stack traces and HTTP bodies can contain source or secrets.
          log.warn("provider_failure job={} fileIndex={} attempt={} status={} kind={} exception={} elapsedMs={} retryMs={}",
              jobId, fileIndex, attempts, status, failure, ex.getClass().getSimpleName(),
              millis(elapsed), retry ? delay : 0);
          if (!retry) break;
        } finally {
          gate.release();
        }
        sleeper.sleep(delay);
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      failure = "INTERRUPTED";
    }
    log.warn("provider_fallback job={} fileIndex={} attempts={} kind={} status={}",
        jobId, fileIndex, attempts, failure, status);
    return new Answer(List.of(), attempts, millis(nanos), status, failure);
  }

  private static long millis(long nanos) { return TimeUnit.NANOSECONDS.toMillis(nanos); }

  private long jitter(int attempt) {
    long upper = Math.min(policy.maxBackoffMs(), ((long) policy.initialBackoffMs()) << (attempt - 1));
    return ThreadLocalRandom.current().nextLong(Math.max(1, upper / 2), upper + 1);
  }

  static long retryAfterMs(HttpHeaders headers, Instant now) {
    String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
    if (value == null) return 0;
    try {
      return Math.clamp(Long.parseLong(value.strip()), 0L, 86_400L) * 1000L;
    } catch (NumberFormatException ignored) {
      try {
        var date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        return Math.clamp(Duration.between(now, date).toMillis(), 0L, 86_400_000L);
      } catch (DateTimeException | ArithmeticException invalid) {
        return 0;
      }
    }
  }
}
