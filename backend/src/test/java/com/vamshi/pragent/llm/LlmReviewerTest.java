package com.vamshi.pragent.llm;

import com.vamshi.pragent.config.ProviderPolicy;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.web.client.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LlmReviewerTest {
  private final LlmAdapter.Request request = new LlmAdapter.Request("repo", List.of(new FileDiff("test.java", List.of(), "+test")), List.of(), "ctx");
  private final LlmAdapter adapter = mock(LlmAdapter.class);
  private final AtomicLong clock = new AtomicLong();
  private final List<Long> sleeps = new ArrayList<>();
  private final ProviderPolicy policy = new ProviderPolicy(2, 60000, 2, 100, 3000);
  private final RequestGate gate = new RequestGate(policy, clock::get, this::sleep);
  private final LlmReviewer reviewer = new LlmReviewer(adapter, policy, gate, this::sleep);
  { when(adapter.isConfigured()).thenReturn(true); }
  private void sleep(long ms) { sleeps.add(ms); clock.addAndGet(ms); }
  private LlmReviewer.Answer attempt() { return reviewer.review(4, 1, request, () -> null); }

  @Test void invalidLimitsFailAtStartup() {
    assertThrows(IllegalArgumentException.class, () -> new ProviderPolicy(0,10,1,1,100));
    assertThrows(IllegalArgumentException.class, () -> new ProviderPolicy(2,0,1,1,100));
    assertThrows(IllegalArgumentException.class, () -> new ProviderPolicy(2,10,10,1,100));
    assertThrows(IllegalArgumentException.class, () -> new ProviderPolicy(2,10,1,200,100));
  }

  @Test void retryAfterSupportsHttpDatesAndSeconds() {
    var headers = new HttpHeaders();
    var at = Instant.parse("2026-12-15T15:00:00Z");
    headers.set("Retry-After", "Tue, 15 Dec 2026 15:00:07 GMT");
    assertEquals(7000, LlmReviewer.retryAfterMs(headers, at));
    headers.set("Retry-After", "invalid");
    assertEquals(0, LlmReviewer.retryAfterMs(headers, at));
    headers.set("Retry-After", "3");
    assertEquals(3000, LlmReviewer.retryAfterMs(headers, at));
  }

  @Test void retriesTransientErrorsWithBoundedJitter() throws Exception {
    when(adapter.review(request))
        .thenThrow(new ResourceAccessException("network"))
        .thenThrow(new HttpServerErrorException(HttpStatus.BAD_GATEWAY))
        .thenReturn(List.of(List.of()));
    var reply = attempt();
    assertTrue(reply.valid());
    assertEquals(3, reply.attempts());
    assertTrue(sleeps.get(0) >= 50 && sleeps.get(0) <= 100);
    assertTrue(sleeps.get(1) >= 100 && sleeps.get(1) <= 200);
  }

  @Test void permanentHttpErrorsNeverRetry() throws Exception {
    when(adapter.review(request)).thenThrow(new HttpClientErrorException(HttpStatus.FORBIDDEN));
    var result = attempt();
    assertFalse(result.valid());
    assertEquals(403, result.httpStatus());
    assertEquals(1, result.attempts());
    assertTrue(sleeps.isEmpty());
  }

  @Test void rateLimitAppliesToRetriesAndSubsequentJobs() throws Exception {
    var slow = new ProviderPolicy(2, 6, 2, 100, 3000);
    var client = new LlmReviewer(adapter, slow, new RequestGate(slow, clock::get, this::sleep), this::sleep);
    when(adapter.review(request)).thenThrow(new HttpServerErrorException(HttpStatus.BAD_GATEWAY));
    assertEquals(3, client.review(1, 1, request, () -> null).attempts());
    assertEquals(20000, clock.get());
    assertEquals(3, client.review(2, 1, request, () -> null).attempts());
    assertEquals(50000, clock.get());
  }

  @Test void longRetryAfterDefersOtherJobsWithoutBlockingWorkers() throws Exception {
    HttpHeaders h = new HttpHeaders();
    h.set("Retry-After", "60");
    when(adapter.review(request)).thenThrow(new HttpClientErrorException(
        HttpStatus.TOO_MANY_REQUESTS, "rate limited", h, new byte[0], StandardCharsets.UTF_8)).thenReturn(List.of(List.of()));
    assertEquals(429, attempt().httpStatus());
    var second = reviewer.review(5, 1, request, () -> null);
    assertEquals(0, second.attempts());
    assertEquals("PROVIDER_COOLDOWN", second.failure());
    assertTrue(sleeps.isEmpty());
    clock.set(60000);
    assertTrue(attempt().valid());
  }

  @Test void afterThreeRefusalsInARowNobodyAsksForAWhile() throws Exception {
    when(adapter.review(request)).thenThrow(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS));
    assertEquals(3, attempt().attempts());
    var next = attempt();
    assertEquals(0, next.attempts());
    assertEquals("PROVIDER_COOLDOWN", next.failure());
    assertTrue(reviewer.restingMs() > 800_000);

    clock.addAndGet(RequestGate.REST_MS);
    assertEquals(0, reviewer.restingMs());
    reset(adapter);
    when(adapter.isConfigured()).thenReturn(true);
    when(adapter.review(request)).thenReturn(List.of(List.of()));
    assertTrue(attempt().valid());
  }

  @Test void aDailyLimitIsRecognizedAtTheFirstRefusal() throws Exception {
    when(adapter.review(request)).thenThrow(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS, "", new HttpHeaders(),
        "{\"quotaId\":\"GenerateRequestsPerDayPerProjectPerModel-FreeTier\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    assertEquals(1, attempt().attempts());
    assertTrue(reviewer.restingMs() > 0);
  }

  @Test void aReviewNobodyWantsAnyMoreDoesNotAsk() throws Exception {
    assertEquals("NOT_WANTED", reviewer.review(4, 1, request, () -> "NOT_WANTED").failure());
    verify(adapter, never()).review(any());
  }

  @Test void interruptionRestoresFlagAndReturnsPermit() throws Exception {
    when(adapter.review(request)).thenThrow(new InterruptedException()).thenReturn(List.of(List.of()));
    try {
      assertEquals("INTERRUPTED", attempt().failure());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally { Thread.interrupted(); }
    assertTrue(attempt().valid());
  }

  @Test void concurrentJobsShareTheSameInflightLimit() throws Exception {
    AtomicInteger active = new AtomicInteger(), peak = new AtomicInteger();
    CountDownLatch firstPair = new CountDownLatch(2);
    when(adapter.review(request)).thenAnswer(inv -> {
      peak.accumulateAndGet(active.incrementAndGet(), Math::max);
      try {
        firstPair.countDown();
        assertTrue(firstPair.await(3, TimeUnit.SECONDS));
        Thread.sleep(20);
        return List.of(List.of());
      } finally { active.decrementAndGet(); }
    });
    var service = new LlmReviewer(List.of(adapter), policy);
    try (var pool = Executors.newFixedThreadPool(8)) {
      var replies = new ArrayList<Future<LlmReviewer.Answer>>();
      for (int i=0; i<8; i++) {
        int id = i;
        replies.add(pool.submit(() -> service.review(id, 1, request, () -> null)));
      }
      for (var reply : replies) assertTrue(reply.get(5, TimeUnit.SECONDS).valid());
    }
    assertEquals(2, peak.get());
  }

  @Test void theNextProviderReadsWhatTheFirstOneCouldNot() throws Exception {
    var backup = mock(LlmAdapter.class);
    when(backup.isConfigured()).thenReturn(true);
    when(adapter.name()).thenReturn("Claude");
    when(backup.name()).thenReturn("Gemini");
    when(adapter.review(request)).thenThrow(HttpClientErrorException.create(HttpStatusCode.valueOf(402), "", HttpHeaders.EMPTY,
        "{\"error\":{\"type\":\"billing_error\"}}".getBytes(StandardCharsets.UTF_8), null));
    when(backup.review(request)).thenReturn(List.of(List.of()));
    var both = new LlmReviewer(List.of(adapter, backup), new ProviderPolicy(2, 60000, 2, 1, 5));
    for (int i = 0; i < 3; i++) {
      var answer = both.review(1, 1, request, () -> null);
      assertTrue(answer.valid());
      assertEquals("Gemini", answer.reader());
    }
    // An empty account is asked once, not for every group. The other one still answers, so nobody is resting.
    verify(adapter, times(1)).review(request);
    assertEquals(0, both.restingMs());
    assertEquals("Claude", both.name());
  }

  @Test void whenNobodyAnswersTheFirstReasonCounts() throws Exception {
    var backup = mock(LlmAdapter.class);
    when(backup.isConfigured()).thenReturn(true);
    when(adapter.name()).thenReturn("Claude");
    when(adapter.review(request)).thenThrow(new InvalidModelResponse());
    when(backup.review(request)).thenThrow(new HttpClientErrorException(HttpStatus.BAD_REQUEST));
    var answer = new LlmReviewer(List.of(adapter, backup), new ProviderPolicy(2, 60000, 0, 1, 5)).review(1, 1, request, () -> null);
    assertEquals("INVALID_RESPONSE", answer.failure());
    assertEquals("Claude", answer.reader());
    assertEquals(2, answer.attempts());
  }

  @Test void anAccountThatReachedItsLimitIsLeftAlone() throws Exception {
    when(adapter.review(request)).thenThrow(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "", HttpHeaders.EMPTY,
        "{\"error\":{\"type\":\"rate_limit_error\",\"details\":{\"error_code\":\"enforced_spend_limit_reached\"}}}".getBytes(StandardCharsets.UTF_8), null));
    assertEquals(1, attempt().attempts());
    assertEquals("PROVIDER_COOLDOWN", attempt().failure());
    assertTrue(reviewer.restingMs() > 0);
  }
}
