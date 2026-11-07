package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.service.DraftGenerationRecoveryStore.Candidate;
import com.ssafy.nightingale.charting.service.DraftGenerationRecoveryStore.Kind;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 대기·실행 중 중복 제거. 큐 거절 시 DB 예약을 남기며 호출 스레드에서 GMS를 실행하지 않는다. */
@Component
@Slf4j
public class DraftGenerationQueue {
  private final DraftGenerationService generation;
  private final DraftRegenerationService regeneration;
  private final DraftGenerationRecoveryStore store;
  private final boolean enabled;
  private final ThreadPoolExecutor executor;
  private final Set<Candidate> active = ConcurrentHashMap.newKeySet();
  private final Set<Candidate> rerun = ConcurrentHashMap.newKeySet();
  private final AtomicInteger pending = new AtomicInteger();

  public DraftGenerationQueue(
      DraftGenerationService generation,
      DraftRegenerationService regeneration,
      DraftGenerationRecoveryStore store,
      ChartingProperties properties) {
    this.generation = generation;
    this.regeneration = regeneration;
    this.store = store;
    var settings = properties.draftGeneration();
    this.enabled = settings.enabled();
    AtomicInteger sequence = new AtomicInteger();
    this.executor =
        new ThreadPoolExecutor(
            settings.threads(),
            settings.threads(),
            0,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(settings.queueCapacity()),
            runnable -> {
              Thread thread =
                  new Thread(runnable, "draft-generation-" + sequence.incrementAndGet());
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
  }

  public Submission submitGenerate(UUID captureId) {
    return submit(new Candidate(captureId, Kind.GENERATE));
  }

  public Submission submitRegenerate(UUID draftId) {
    return submit(new Candidate(draftId, Kind.REGENERATE));
  }

  /** 외부 트랜잭션에 합류한 교정도 커밋 전 큐에 노출하지 않는다. 예약 자체는 DB에 남는다. */
  public void submitRegenerateAfterCommit(UUID id) {
    if (TransactionSynchronizationManager.isActualTransactionActive()
        && TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              submitRegenerate(id);
            }
          });
    } else submitRegenerate(id);
  }

  Submission submit(Candidate task) {
    if (!enabled) return Submission.DISABLED;
    // 중복 제출 기록과 실행 완료의 제거를 같은 잠금으로 묶어 재실행 신호 유실을 막는다.
    synchronized (active) {
      if (!active.add(task)) {
        if (task.kind() == Kind.REGENERATE) rerun.add(task);
        return Submission.ALREADY_QUEUED;
      }
      pending.incrementAndGet();
    }
    try {
      executor.execute(() -> run(task));
      return Submission.QUEUED;
    } catch (RejectedExecutionException e) {
      synchronized (active) {
        active.remove(task);
        rerun.remove(task);
      }
      pending.decrementAndGet();
      log.warn(
          "Draft generation rejected; DB recovery will retry id={} kind={}",
          task.id(),
          task.kind());
      return Submission.REJECTED;
    }
  }

  private void run(Candidate task) {
    Integer attempt = null;
    boolean completed = false;
    try {
      if (task.kind() == Kind.GENERATE) {
        attempt = store.claimCapture(task.id(), Instant.now()).orElse(null);
        if (attempt != null) generation.generate(task.id());
      } else regeneration.regenerate(task.id());
      completed = true;
    } catch (RuntimeException e) {
      log.error("Draft generation execution failed id={} kind={}", task.id(), task.kind(), e);
      if (attempt != null) {
        try {
          store.failedCapture(task.id(), attempt, Instant.now());
        } catch (RuntimeException storeFailure) {
          log.error(
              "Draft recovery schedule failed; lease will expire captureId={}",
              task.id(),
              storeFailure);
        }
      }
    } finally {
      boolean requested;
      synchronized (active) {
        requested = rerun.remove(task);
        active.remove(task);
      }
      try {
        // 환자 변경의 새 예약은 회수 주기를 기다리지 않는다. backoff·성공·상한은 DB 조건으로 제외한다.
        // 저장 장애가 난 작업은 즉시 반복하지 않고 기존 회수 예약에 맡긴다.
        if (completed && requested && store.regenerationDue(task.id(), Instant.now())) submit(task);
      } catch (RuntimeException e) {
        log.error(
            "Draft follow-up submission failed; DB recovery will retry draftId={}", task.id(), e);
      } finally {
        // 후속 제출 확인까지 포함하므로 awaitIdle이 중간의 active 공백을 완료로 오인하지 않는다.
        pending.decrementAndGet();
      }
    }
  }

  public int activeCount() {
    return active.size();
  }

  public boolean awaitIdle(Duration timeout) throws InterruptedException {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (pending.get() > 0) {
      if (System.nanoTime() >= deadline) return false;
      Thread.sleep(10);
    }
    return true;
  }

  @PreDestroy
  public void shutdown() throws InterruptedException {
    executor.shutdown();
    if (!executor.awaitTermination(15, TimeUnit.SECONDS)) executor.shutdownNow();
  }

  public enum Submission {
    QUEUED,
    ALREADY_QUEUED,
    REJECTED,
    DISABLED
  }
}
