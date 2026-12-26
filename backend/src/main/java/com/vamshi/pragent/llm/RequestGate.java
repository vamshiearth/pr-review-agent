package com.vamshi.pragent.llm;

import com.vamshi.pragent.config.ProviderPolicy;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Paces the attempts of all jobs together, including retries, and stops asking a provider that
 * keeps saying no. Waiting happens outside the monitor, so a pause reaches the workers in line.
 */
final class RequestGate {
  @FunctionalInterface
  interface Sleeper { void sleep(long ms) throws InterruptedException; }

  /** This many refusals in a row mean the quota is used up, not that we were a little too fast. */
  static final int REFUSALS_BEFORE_A_REST = 3;
  static final long REST_MS = TimeUnit.MINUTES.toMillis(15);

  private final Semaphore slots;
  private final LongSupplier now;
  private final Sleeper sleeper;
  private final int spacingMs;
  private final int maxWaitMs;
  private long nextStart;
  private long pausedUntil;
  private int refusals;

  RequestGate(ProviderPolicy policy) {
    this(policy, () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()), Thread::sleep);
  }

  RequestGate(ProviderPolicy policy, LongSupplier now, Sleeper sleeper) {
    this.now = now;
    this.sleeper = sleeper;
    this.slots = new Semaphore(policy.maxConcurrency(), true);
    this.spacingMs = Math.ceilDiv(60_000, policy.requestsPerMinute());
    this.maxWaitMs = policy.maxBackoffMs();
    this.nextStart = this.pausedUntil = now.getAsLong();
  }

  boolean acquire() throws InterruptedException {
    slots.acquire();
    boolean granted = false;
    try {
      while (true) {
        long delay;
        synchronized (this) {
          long t = now.getAsLong();
          // Do not pin a worker for a long quota reset or retry before the provider permits.
          if (pausedUntil - t > maxWaitMs) return false;
          delay = Math.max(nextStart, pausedUntil) - t;
          if (delay <= 0) {
            nextStart = t + spacingMs;
            granted = true;
            return true;
          }
        }
        sleeper.sleep(delay);
      }
    } finally {
      if (!granted) slots.release();
    }
  }

  /** The provider said it is too busy, or that we asked too often. */
  synchronized void refused(long delayMs, boolean quotaUsedUp) {
    boolean rest = ++refusals >= REFUSALS_BEFORE_A_REST || quotaUsedUp;
    pausedUntil = Math.max(pausedUntil, now.getAsLong() + (rest ? Math.max(delayMs, REST_MS) : delayMs));
  }

  synchronized void answered() { refusals = 0; }

  /** Milliseconds until the provider is asked again, or 0. */
  synchronized long restingMs() { return Math.max(0, pausedUntil - now.getAsLong()); }

  void release() { slots.release(); }
}
