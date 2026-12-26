package com.vamshi.pragent.review;

import com.vamshi.pragent.domain.Enums.JobStatus;
import com.vamshi.pragent.domain.ReviewJob;
import com.vamshi.pragent.repo.ReviewJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static com.vamshi.pragent.repo.ReviewJobRepository.UNFINISHED;

/**
 * Hands jobs to the review threads and picks up the ones that were dropped.
 *
 * The thread pool's queue lives in memory, so a restart, a sleeping host or a
 * full queue used to leave a job QUEUED or RUNNING forever. The database row is
 * now the source of truth: while this instance holds a job it refreshes
 * updated_at, and any unfinished job that has gone quiet is taken over.
 */
@Component
public class ReviewDispatcher {
  static final Duration QUIET = Duration.ofMinutes(3);
  static final Duration TOO_OLD = Duration.ofHours(6);
  static final int MAX_ATTEMPTS = 3;
  private static final Logger log = LoggerFactory.getLogger(ReviewDispatcher.class);

  private final ReviewService review;
  private final ReviewJobRepository jobs;
  private final Executor executor;
  private final Set<Long> held = ConcurrentHashMap.newKeySet();

  public ReviewDispatcher(ReviewService review, ReviewJobRepository jobs,
                          @Qualifier("reviewExecutor") Executor executor) {
    this.review = review;
    this.jobs = jobs;
    this.executor = executor;
  }

  public void dispatch(Long jobId) {
    if (!held.add(jobId)) return;
    try {
      executor.execute(() -> {
        try {
          review.runReview(jobId);
        } finally {
          held.remove(jobId);
        }
      });
    } catch (RejectedExecutionException full) {
      held.remove(jobId);
      log.warn("review_deferred job={} reason=queue_full", jobId);
    }
  }

  @Scheduled(initialDelayString = "${pragent.recovery.initial-delay-ms:15000}",
             fixedDelayString = "${pragent.recovery.interval-ms:30000}")
  public void recover() {
    var now = Instant.now();
    var mine = List.copyOf(held);
    if (!mine.isEmpty()) jobs.heartbeat(mine, UNFINISHED, now);

    var staleBefore = now.minus(QUIET);
    for (ReviewJob job : jobs.findAbandoned(UNFINISHED, staleBefore)) {
      if (held.contains(job.id) || jobs.claimAbandoned(job.id, UNFINISHED, staleBefore, now) == 0) continue;
      boolean replaced = !Objects.equals(job.headSha, job.pullRequest.headSha);
      String stop = replaced ? "A newer push took its place" : reasonToStop(job, now);
      if (stop == null) {
        log.info("review_recovered job={} attempts={}", job.id, job.attempts);
        dispatch(job.id);
      } else {
        log.warn("review_abandoned job={} reason={}", job.id, stop);
        job.status = replaced ? JobStatus.REPLACED : JobStatus.FAILED;
        job.errorMessage = stop;
        job.finishedAt = now;
        jobs.save(job);
      }
    }
  }

  private static String reasonToStop(ReviewJob job, Instant now) {
    if (job.createdAt.isBefore(now.minus(TOO_OLD))) return "Interrupted, and too old to resume";
    if (job.attempts >= MAX_ATTEMPTS) return "Interrupted " + job.attempts + " times";
    return null;
  }
}
