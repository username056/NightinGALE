package com.ssafy.nightingale.charting.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 삭제되지 않은 RustFS 객체를 전용 단일 스케줄러로 찾아 worker 큐에 다시 넣는다. 같은 주기에 접수에 쓰이지 않고 보존 시간이 지난 음성도 삭제 처리해 회수
 * 대상으로 넘긴다
 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
class AudioObjectDeletionRecovery {

  private final AudioObjectDeletionStore store;
  private final AudioObjectDeletionWorker worker;
  private final NightingaleProperties.Storage settings;
  private ScheduledExecutorService scheduler;

  AudioObjectDeletionRecovery(
      AudioObjectDeletionStore store,
      AudioObjectDeletionWorker worker,
      NightingaleProperties properties) {
    this.store = store;
    this.worker = worker;
    this.settings = properties.storage();
  }

  @PostConstruct
  void start() {
    long interval = settings.deletionRecoveryInterval().toMillis();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("audio-delete-recovery").factory());
    scheduler.scheduleWithFixedDelay(this::recoverNow, interval, interval, TimeUnit.MILLISECONDS);
  }

  void recoverNow() {
    try {
      recover();
    } catch (RuntimeException e) {
      log.error("Audio object deletion recovery failed", e);
    }
  }

  public synchronized int recover() {
    markUnused();
    int batch = Math.max(1, settings.deletionBatchSize());
    Instant before = Instant.now().minus(settings.deletionGrace());
    int submitted = 0;
    for (UUID audioAssetId : store.candidates(before, batch + worker.activeCount())) {
      AudioObjectDeletionWorker.Submission result = worker.submit(audioAssetId);
      if (result == AudioObjectDeletionWorker.Submission.REJECTED) {
        break;
      }
      if (result == AudioObjectDeletionWorker.Submission.QUEUED && ++submitted >= batch) {
        break;
      }
    }
    return submitted;
  }

  /** 업로드 뒤 앱이 녹음을 취소했거나 접수에 실패해 남은 음성 */
  private void markUnused() {
    Duration retention = settings.unusedAudioRetention();
    if (retention == null) {
      return;
    }
    Instant now = Instant.now();
    int marked = store.markUnusedDeleted(now.minus(retention), now);
    if (marked > 0) {
      log.info("Unused audio assets marked deleted count={}", marked);
    }
  }

  @PreDestroy
  void stop() {
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
  }
}
