package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import jakarta.annotation.PreDestroy;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 접수 커밋 → 초안 생성 시작(#320)
 *
 * <ul>
 *   <li>AFTER_COMMIT 으로 받아 커밋된 접수만 처리. 받은 즉시 전용 스레드로 넘김(접수 응답은 GMS 를 기다리지 않음)
 *   <li>전용 스레드·크기 제한 큐를 직접 둠: 공용 Executor 빈을 만들면 Boot 기본 실행기 설정에 영향
 *   <li>큐가 차면 거절하고 경고 로그만 남김. 커밋 직후 콜백에서 예외를 올리면 이미 커밋된 접수 요청이 실패로 보임
 *   <li>알려진 한계: 메모리 큐라 거절·처리 중 재시작 시 초안이 생기지 않음(MVP 복구 없음)
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "nightingale.charting.draft-generation",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class DraftGenerationListener {

  private static final long SHUTDOWN_WAIT_SECONDS = 15;

  private final DraftGenerationService generationService;
  private final ThreadPoolExecutor executor;

  public DraftGenerationListener(
      DraftGenerationService generationService, ChartingProperties properties) {
    this.generationService = generationService;
    ChartingProperties.DraftGeneration settings = properties.draftGeneration();
    AtomicInteger sequence = new AtomicInteger();
    this.executor =
        new ThreadPoolExecutor(
            settings.threads(),
            settings.threads(),
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(settings.queueCapacity()),
            runnable -> new Thread(runnable, "draft-generation-" + sequence.incrementAndGet()),
            new ThreadPoolExecutor.AbortPolicy());
  }

  @TransactionalEventListener
  public void on(CaptureAcceptedEvent event) {
    UUID captureId = event.captureId();
    try {
      executor.execute(() -> run(captureId));
    } catch (RejectedExecutionException e) {
      log.warn("Draft generation rejected, queue full or shutting down: captureId={}", captureId);
    }
  }

  private void run(UUID captureId) {
    try {
      generationService.generate(captureId);
    } catch (RuntimeException e) {
      log.error("Draft generation failed: captureId={}", captureId, e);
    }
  }

  /** 종료 시 새 작업은 받지 않고, 진행 중인 생성은 제한시간까지 기다림 */
  @PreDestroy
  void shutdown() throws InterruptedException {
    executor.shutdown();
    if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
      log.warn("Draft generation executor did not finish in {}s", SHUTDOWN_WAIT_SECONDS);
      executor.shutdownNow();
    }
  }
}
