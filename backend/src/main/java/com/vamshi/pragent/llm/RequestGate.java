package com.vamshi.pragent.llm;

import com.vamshi.pragent.config.ProviderPolicy;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Pace attempts across all jobs, including retries. Wait outside the monitor
 * so a provider cooldown can be published while other workers are queued. */
final class RequestGate {
  @FunctionalInterface
  interface Sleeper { void sleep(long ms) throws InterruptedException; }

  private final Semaphore slots;
  private final LongSupplier now;
  private final Sleeper sleeper;
  private final int spacingMs;
  private final int maxWaitMs;
  private long nextStart;
  private long pausedUntil;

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

  synchronized void pause(long delayMs) {
    pausedUntil = Math.max(pausedUntil, now.getAsLong() + delayMs);
  }

  void release() { slots.release(); }
}
