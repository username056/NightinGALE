package com.ssafy.nightingale.charting.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 객체 저장소 삭제 전용 bounded worker. 거절·실패해도 DB tombstone이 남아 회수된다. */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
class AudioObjectDeletionWorker {

  private static final long SHUTDOWN_WAIT_SECONDS = 10;

  private final AudioObjectDeleter deleter;
  private final ThreadPoolExecutor executor;
  private final Set<UUID> active = ConcurrentHashMap.newKeySet();
  private final AtomicInteger pending = new AtomicInteger();

  AudioObjectDeletionWorker(AudioObjectDeleter deleter, NightingaleProperties properties) {
    this.deleter = deleter;
    NightingaleProperties.Storage settings = properties.storage();
    int threads = Math.max(1, settings.deletionWorkerThreads());
    AtomicInteger sequence = new AtomicInteger();
    this.executor =
        new ThreadPoolExecutor(
            threads,
            threads,
            0,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(Math.max(1, settings.deletionQueueCapacity())),
            runnable -> {
              Thread thread =
                  new Thread(runnable, "audio-delete-worker-" + sequence.incrementAndGet());
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
  }

  Submission submit(UUID audioAssetId) {
    if (!active.add(audioAssetId)) {
      return Submission.ALREADY_QUEUED;
    }
    pending.incrementAndGet();
    try {
      executor.execute(() -> run(audioAssetId));
      return Submission.QUEUED;
    } catch (RejectedExecutionException e) {
      active.remove(audioAssetId);
      pending.decrementAndGet();
      log.warn(
          "audio delete rejected, queue full or shutting down; recovery will retry audioAssetId={}",
          audioAssetId);
      return Submission.REJECTED;
    }
  }

  private void run(UUID audioAssetId) {
    try {
      deleter.delete(audioAssetId);
    } catch (RuntimeException e) {
      log.warn("audio object delete failed; recovery will retry audioAssetId={}", audioAssetId, e);
    } finally {
      active.remove(audioAssetId);
      pending.decrementAndGet();
    }
  }

  int activeCount() {
    return active.size();
  }

  public boolean awaitIdle(Duration timeout) throws InterruptedException {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (pending.get() > 0) {
      if (System.nanoTime() >= deadline) {
        return false;
      }
      Thread.sleep(10);
    }
    return true;
  }

  enum Submission {
    QUEUED,
    ALREADY_QUEUED,
    REJECTED
  }

  @PreDestroy
  void shutdown() throws InterruptedException {
    executor.shutdown();
    if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
      executor.shutdownNow();
    }
  }
}
