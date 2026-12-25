package com.vamshi.pragent.review;

import com.vamshi.pragent.repo.ReviewJobRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewDispatcherTest {
  private final ReviewService review = mock(ReviewService.class);
  private final ReviewJobRepository jobs = mock(ReviewJobRepository.class);

  @Test void fullQueueDoesNotFailTheWebhookAndTheJobCanBePickedUpLater() {
    boolean[] full = {true};
    var dispatcher = new ReviewDispatcher(review, jobs, task -> {
      if (full[0]) throw new RejectedExecutionException("queue full");
      task.run();
    });

    assertDoesNotThrow(() -> dispatcher.dispatch(5L));
    verifyNoInteractions(review);

    full[0] = false;
    dispatcher.dispatch(5L);
    verify(review).runReview(5L);
  }

  @Test void waitingJobIsKeptAliveAndNotStartedTwice() {
    var waiting = new ArrayDeque<Runnable>();
    var dispatcher = new ReviewDispatcher(review, jobs, waiting::add);
    dispatcher.dispatch(5L);
    dispatcher.dispatch(5L);
    assertEquals(1, waiting.size());

    dispatcher.recover();
    verify(jobs).heartbeat(eq(List.of(5L)), any(), any(Instant.class));

    waiting.remove().run();
    dispatcher.recover();
    verify(jobs, times(1)).heartbeat(any(), any(), any());
  }
}
