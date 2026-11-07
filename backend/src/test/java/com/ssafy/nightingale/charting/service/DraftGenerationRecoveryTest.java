package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.service.DraftGenerationRecoveryStore.Candidate;
import com.ssafy.nightingale.charting.service.DraftGenerationRecoveryStore.Kind;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DraftGenerationRecoveryTest {
  private final DraftGenerationRecoveryStore store = mock(DraftGenerationRecoveryStore.class);
  private final DraftGenerationQueue queue = mock(DraftGenerationQueue.class);
  private final ChartingProperties props =
      new ChartingProperties(
          new ChartingProperties.DraftGeneration(
              true,
              1,
              5,
              new ChartingProperties.Recovery(
                  Duration.ofMinutes(1), Duration.ofMinutes(2), Duration.ofHours(24), 1, 5),
              new ChartingProperties.Regeneration(3, Duration.ofMinutes(1))));
  private final DraftGenerationRecovery recovery = new DraftGenerationRecovery(store, queue, props);

  @Test
  void queuedCandidatesDoNotOccupyTheWholeRecoveryBatch() {
    Candidate active = new Candidate(UUID.randomUUID(), Kind.GENERATE);
    Candidate next = new Candidate(UUID.randomUUID(), Kind.REGENERATE);
    given(queue.activeCount()).willReturn(1);
    given(store.candidates(any(), eq(2))).willReturn(List.of(active, next));
    given(queue.submit(active)).willReturn(DraftGenerationQueue.Submission.ALREADY_QUEUED);
    given(queue.submit(next)).willReturn(DraftGenerationQueue.Submission.QUEUED);
    assertThat(recovery.recover()).isEqualTo(1);
    verify(queue).submit(next);
  }

  @Test
  void rejectionStopsTheScanAndNextCycleContinues() {
    Candidate first = new Candidate(UUID.randomUUID(), Kind.REGENERATE);
    Candidate next = new Candidate(UUID.randomUUID(), Kind.GENERATE);
    given(queue.activeCount()).willReturn(1);
    given(store.candidates(any(), eq(2))).willReturn(List.of(first, next));
    given(queue.submit(first))
        .willReturn(
            DraftGenerationQueue.Submission.REJECTED, DraftGenerationQueue.Submission.QUEUED);
    assertThat(recovery.recover()).isZero();
    verify(queue, never()).submit(next);
    assertThat(recovery.recover()).isEqualTo(1);
  }

  @Test
  void scannerExceptionDoesNotCancelSubsequentScheduledRuns() {
    given(store.candidates(any(), eq(1)))
        .willThrow(new IllegalStateException("DB down"))
        .willReturn(List.of());
    recovery.recoverNow();
    recovery.recoverNow();
  }
}
