package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.ChartingProperties;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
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
  private final CountDownLatch release = new CountDownLatch(1);
  private final DraftGenerationListener listener =
      new DraftGenerationListener(
          service, new ChartingProperties(new ChartingProperties.DraftGeneration(true, 1, 1)));

  @AfterEach
  void tearDown() throws InterruptedException {
    release.countDown();
    listener.shutdown();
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
  void failureInOneGenerationDoesNotStopTheNext() {
    willAnswer(
            invocation -> {
              throw new IllegalStateException("boom");
            })
        .willAnswer(invocation -> Optional.empty())
        .given(service)
        .generate(any());

    listener.on(new CaptureAcceptedEvent(UUID.randomUUID()));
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
}
