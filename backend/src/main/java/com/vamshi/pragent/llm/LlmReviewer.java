package com.vamshi.pragent.llm;

import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.llm.LlmAdapter.Request;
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
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Asks the AI about a group of files, within the budget that all jobs share. */
@Component
public final class LlmReviewer {
  private static final Logger log = LoggerFactory.getLogger(LlmReviewer.class);
  /** What providers write when the allowance is gone for longer than a minute. */
  private static final Pattern QUOTA = Pattern.compile("per ?day|insufficient_quota|daily limit", Pattern.CASE_INSENSITIVE);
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

  public String model() { return adapter.model(); }

  /** Milliseconds until the AI is asked again after it ran out of quota, or 0. */
  public long restingMs() { return gate.restingMs() > policy.maxBackoffMs() ? gate.restingMs() : 0; }

  /** Findings per file, or the reason why there are none. */
  public record Answer(List<List<FindingDraft>> drafts, int attempts, long providerMs, Integer httpStatus, String failure) {
    public boolean valid() { return failure == null; }

    /** A provider that is up, but wrote something we could not read. */
    public boolean unreadable() { return "INVALID_RESPONSE".equals(failure); }
  }

  /** @param stop a reason to give up, or null. Asked before every attempt. */
  public Answer review(long jobId, int group, Request request, Supplier<String> stop) {
    int attempts = 0;
    long nanos = 0;
    Integer status = null;
    String failure = null;
    try {
      while (true) {
        String reason = stop.get();
        if (reason != null) {
          failure = reason;
          break;
        }
        if (!gate.acquire()) {
          if (failure == null) failure = "PROVIDER_COOLDOWN";
          break;
        }
        attempts++;
        long start = System.nanoTime();
        long delay;
        try {
          var drafts = List.copyOf(Objects.requireNonNull(adapter.review(request)));
          nanos += System.nanoTime() - start;
          gate.answered();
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
          boolean transientError = ex instanceof ResourceAccessException
              || (status != null && (status == 408 || status == 429 || status >= 500 && status < 600));
          long retryAfter = response == null ? 0 : retryAfterMs(response.getResponseHeaders(), Instant.now());
          delay = Math.max(jitter(attempts), retryAfter);
          if (ex instanceof InvalidModelResponse) gate.answered();
          else if (status != null && (status == 429 || status == 503))
            gate.refused(delay, status == 429 && QUOTA.matcher(response.getResponseBodyAsString()).find());
          boolean retry = transientError && attempts <= policy.maxRetries()
              && delay <= policy.maxBackoffMs() && !Thread.currentThread().isInterrupted();
          // Exception messages, stack traces and HTTP bodies can contain source or secrets.
          log.warn("provider_failure job={} group={} attempt={} status={} kind={} exception={} elapsedMs={} retryMs={}",
              jobId, group, attempts, status, failure, ex.getClass().getSimpleName(), millis(elapsed), retry ? delay : 0);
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
    log.warn("provider_fallback job={} group={} files={} attempts={} kind={} status={}",
        jobId, group, request.files().size(), attempts, failure, status);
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
