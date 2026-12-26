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

/** Asks the AI about a group of files, within the budget that all jobs share. The next one is asked when the first can't. */
@Component
public final class LlmReviewer {
  private static final Logger log = LoggerFactory.getLogger(LlmReviewer.class);
  /** What providers write when the allowance is gone for longer than a minute. */
  private static final Pattern QUOTA = Pattern.compile("per ?day|insufficient_quota|daily limit|spend_limit|spend limit|credit balance|usage limits", Pattern.CASE_INSENSITIVE);
  /** Every provider has its own budget, so one that ran out doesn't silence the other. */
  private record Provider(LlmAdapter adapter, RequestGate gate) {}

  private final List<Provider> providers;
  private final ProviderPolicy policy;
  private final RequestGate.Sleeper sleeper;

  @Autowired
  public LlmReviewer(List<LlmAdapter> adapters, ProviderPolicy policy) {
    this(adapters.stream().map(adapter -> new Provider(adapter, new RequestGate(policy))).toList(), policy, Thread::sleep);
  }

  LlmReviewer(LlmAdapter adapter, ProviderPolicy policy, RequestGate gate, RequestGate.Sleeper sleeper) {
    this(List.of(new Provider(adapter, gate)), policy, sleeper);
  }

  private LlmReviewer(List<Provider> providers, ProviderPolicy policy, RequestGate.Sleeper sleeper) {
    this.providers = providers;
    this.policy = policy;
    this.sleeper = sleeper;
  }

  private List<Provider> configured() { return providers.stream().filter(provider -> provider.adapter.isConfigured()).toList(); }

  public boolean isConfigured() { return !configured().isEmpty(); }

  public String model() { return configured().getFirst().adapter.model(); }

  /** Who reads the pull requests, for people. */
  public String name() { return configured().getFirst().adapter.name(); }

  /** Milliseconds until any AI is asked again after all of them ran out of quota, or 0. */
  public long restingMs() {
    long shortest = configured().stream().mapToLong(provider -> provider.gate.restingMs()).min().orElse(0);
    return shortest > policy.maxBackoffMs() ? shortest : 0;
  }

  /**
   * Findings per file, or the reason why there are none.
   *
   * @param reader who answered, or who was asked first when nobody did
   */
  public record Answer(List<List<FindingDraft>> drafts, int attempts, long providerMs, Integer httpStatus, String failure, String reader) {
    public boolean valid() { return failure == null; }

    /** A provider that is up, but wrote something we could not read. */
    public boolean unreadable() { return "INVALID_RESPONSE".equals(failure); }
  }

  /** @param stop a reason to give up, or null. Asked before every attempt. */
  public Answer review(long jobId, int group, Request request, Supplier<String> stop) {
    Answer first = null;
    int attempts = 0;
    long providerMs = 0;
    for (var provider : configured()) {
      var answer = ask(provider, jobId, group, request, stop);
      attempts += answer.attempts();
      providerMs += answer.providerMs();
      // The caller asks again with fewer files when an answer about many could not be read.
      if (answer.valid() || answer.unreadable() && request.files().size() > 1)
        return new Answer(answer.drafts(), attempts, providerMs, answer.httpStatus(), answer.failure(), answer.reader());
      if (first == null) first = answer;
      if (stop.get() != null || Thread.currentThread().isInterrupted()) break;
    }
    if (first == null) throw new IllegalStateException("No AI is configured");
    log.warn("provider_fallback job={} group={} files={} attempts={} kind={} status={}",
        jobId, group, request.files().size(), attempts, first.failure(), first.httpStatus());
    return new Answer(List.of(), attempts, providerMs, first.httpStatus(), first.failure(), first.reader());
  }

  private Answer ask(Provider provider, long jobId, int group, Request request, Supplier<String> stop) {
    var adapter = provider.adapter;
    var gate = provider.gate;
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
          return new Answer(drafts, attempts, millis(nanos), null, null, adapter.name());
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
          else if (status != null) {
            // A wrong key or an empty account stays that way for a while, so there is no point in asking for every group.
            boolean closed = List.of(401, 402, 403).contains(status)
                || status < 500 && QUOTA.matcher(response.getResponseBodyAsString()).find();
            if (closed || status == 429 || status == 503 || status == 529) gate.refused(delay, closed);
          }
          boolean retry = transientError && attempts <= policy.maxRetries()
              && delay <= policy.maxBackoffMs() && !Thread.currentThread().isInterrupted();
          // Exception messages, stack traces and HTTP bodies can contain source or secrets.
          log.warn("provider_failure provider={} job={} group={} attempt={} status={} kind={} exception={} elapsedMs={} retryMs={}",
              adapter.name(), jobId, group, attempts, status, failure, ex.getClass().getSimpleName(), millis(elapsed), retry ? delay : 0);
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
    return new Answer(List.of(), attempts, millis(nanos), status, failure, adapter.name());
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
