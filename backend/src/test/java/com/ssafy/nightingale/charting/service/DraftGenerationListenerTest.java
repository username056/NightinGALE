package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.ChartingProperties;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 테스트 프로파일에서 꺼 둔 리스너 경로
 *
 * <ul>
 *   <li>접수 이벤트를 받은 스레드에서 생성 작업을 하지 않고 넘김
 *   <li>큐가 차면 예외 없이 거절(커밋된 접수 요청을 실패로 만들지 않음)
 *   <li>생성 중 예외가 다음 작업을 막지 않음
 * </ul>
 */
class DraftGenerationListenerTest {

  private final DraftGenerationService service = mock(DraftGenerationService.class);
  private final DraftRegenerationService regeneration = mock(DraftRegenerationService.class);
  private final CountDownLatch release = new CountDownLatch(1);
  private final DraftGenerationRecoveryStore store = mock(DraftGenerationRecoveryStore.class);
  private final DraftGenerationQueue queue =
      new DraftGenerationQueue(
          service,
          regeneration,
          store,
          new ChartingProperties(
              new ChartingProperties.DraftGeneration(
                  true,
                  1,
                  1,
                  new ChartingProperties.Recovery(
                      Duration.ofMinutes(1), Duration.ofMinutes(2), Duration.ofHours(24), 20, 5),
                  new ChartingProperties.Regeneration(3, Duration.ofMinutes(1)))));
  private final DraftGenerationListener listener = new DraftGenerationListener(queue);

  @BeforeEach
  void claim() {
    given(store.claimCapture(any(), any())).willReturn(Optional.of(1));
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    release.countDown();
    queue.shutdown();
  }

  @Test
  void fullQueueRejectsWithoutThrowingAndQueuedWorkStillRuns() {
    CountDownLatch started = new CountDownLatch(1);
    willAnswer(
            invocation -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              return Optional.empty();
            })
        .given(service)
        .generate(any());

    listener.on(new CaptureAcceptedEvent(UUID.randomUUID()));
    awaitQuietly(started);
    listener.on(new CaptureAcceptedEvent(UUID.randomUUID()));
    assertThatCode(() -> listener.on(new CaptureAcceptedEvent(UUID.randomUUID())))
        .doesNotThrowAnyException();

    release.countDown();
    verify(service, timeout(2000).times(2)).generate(any());
  }

  @Test
  void failureInOneGenerationDoesNotStopTheNext() throws Exception {
    willAnswer(
            invocation -> {
              throw new IllegalStateException("boom");
            })
        .willAnswer(invocation -> Optional.empty())
        .given(service)
        .generate(any());

    listener.on(new CaptureAcceptedEvent(UUID.randomUUID()));
    assertThat(queue.awaitIdle(Duration.ofSeconds(2))).isTrue();
    listener.on(new CaptureAcceptedEvent(UUID.randomUUID()));

    verify(service, timeout(2000).times(2)).generate(any());
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(2, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void executingCaptureRemainsDeduplicatedAndRejectedTaskCanBeResubmitted() throws Exception {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    UUID third = UUID.randomUUID();
    CountDownLatch started = new CountDownLatch(1);
    willAnswer(
            call -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              return Optional.empty();
            })
        .given(service)
        .generate(first);
    assertThat(queue.submitGenerate(first)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(queue.submitGenerate(first))
        .isEqualTo(DraftGenerationQueue.Submission.ALREADY_QUEUED);
    assertThat(queue.submitGenerate(second)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
    assertThat(queue.submitGenerate(third)).isEqualTo(DraftGenerationQueue.Submission.REJECTED);
    release.countDown();
    assertThat(queue.awaitIdle(Duration.ofSeconds(3))).isTrue();
    assertThat(queue.submitGenerate(third)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
    assertThat(queue.awaitIdle(Duration.ofSeconds(3))).isTrue();
    verify(service).generate(first);
    verify(service).generate(third);
  }

  @Test
  void patientChangeWhileRegeneratingRunsTheNewDueReservationWithoutWaitingForRecovery()
      throws Exception {
    UUID id = UUID.randomUUID();
    CountDownLatch started = new CountDownLatch(1);
    willAnswer(
            call -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              return null;
            })
        .willAnswer(call -> null)
        .given(regeneration)
        .regenerate(id);
    given(store.regenerationDue(eq(id), any())).willReturn(true);
    assertThat(queue.submitRegenerate(id)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    // 중간의 여러 재선택 요청도 후속 작업 하나로 합친다.
    assertThat(queue.submitRegenerate(id))
        .isEqualTo(DraftGenerationQueue.Submission.ALREADY_QUEUED);
    assertThat(queue.submitRegenerate(id))
        .isEqualTo(DraftGenerationQueue.Submission.ALREADY_QUEUED);
    release.countDown();
    assertThat(queue.awaitIdle(Duration.ofSeconds(3))).isTrue();
    verify(regeneration, times(2)).regenerate(id);
  }

  @Test
  void duplicateSubmissionDoesNotBypassANewBackoff() throws Exception {
    UUID id = UUID.randomUUID();
    CountDownLatch started = new CountDownLatch(1);
    willAnswer(
            call -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              return null;
            })
        .given(regeneration)
        .regenerate(id);
    given(store.regenerationDue(eq(id), any())).willReturn(false);
    queue.submitRegenerate(id);
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    queue.submitRegenerate(id);
    release.countDown();
    assertThat(queue.awaitIdle(Duration.ofSeconds(3))).isTrue();
    verify(regeneration).regenerate(id);
  }

  @Test
  void unexpectedRegenerationStorageErrorDoesNotStartAnImmediateRetryLoop() throws Exception {
    UUID id = UUID.randomUUID();
    CountDownLatch started = new CountDownLatch(1);
    willAnswer(
            call -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              throw new IllegalStateException("DB unavailable");
            })
        .given(regeneration)
        .regenerate(id);
    queue.submitRegenerate(id);
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    queue.submitRegenerate(id);
    release.countDown();
    assertThat(queue.awaitIdle(Duration.ofSeconds(3))).isTrue();
    verify(regeneration).regenerate(id);
    verify(store, never()).regenerationDue(any(), any());
  }
}
