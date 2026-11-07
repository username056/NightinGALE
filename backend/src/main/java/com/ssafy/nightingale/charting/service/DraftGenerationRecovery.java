package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 전용 스레드는 후보를 큐에 넣기만 한다. 한 회차가 실패해도 다음 fixed-delay 회차는 계속 실행한다. */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(
    prefix = "nightingale.charting.draft-generation",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class DraftGenerationRecovery {
  private final DraftGenerationRecoveryStore store;
  private final DraftGenerationQueue queue;
  private final ChartingProperties properties;
  private ScheduledExecutorService scheduler;

  @PostConstruct
  void start() {
    long interval = properties.draftGeneration().recovery().interval().toMillis();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("draft-generation-recovery").factory());
    scheduler.scheduleWithFixedDelay(this::recoverNow, interval, interval, TimeUnit.MILLISECONDS);
  }

  void recoverNow() {
    try {
      recover();
    } catch (RuntimeException e) {
      log.error("Draft generation recovery failed", e);
    }
  }

  public synchronized int recover() {
    int batch = properties.draftGeneration().recovery().batchSize();
    int submitted = 0;
    // 대기·실행 중 후보가 맨 앞을 차지해도 그 수만큼 더 읽어 다음 후보를 만난다.
    for (var candidate : store.candidates(Instant.now(), batch + queue.activeCount())) {
      var submission = queue.submit(candidate);
      if (submission == DraftGenerationQueue.Submission.REJECTED
          || submission == DraftGenerationQueue.Submission.DISABLED) break;
      if (submission == DraftGenerationQueue.Submission.QUEUED && ++submitted >= batch) break;
    }
    return submitted;
  }

  @PreDestroy
  void stop() {
    if (scheduler != null) scheduler.shutdownNow();
  }
}
