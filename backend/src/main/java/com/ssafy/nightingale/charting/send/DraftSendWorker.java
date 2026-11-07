package com.ssafy.nightingale.charting.send;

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
import org.springframework.stereotype.Component;

/**
 * EMR 전송 전용 스레드와 크기 제한 큐
 *
 * <ul>
 *   <li>공용 Executor 빈 없이 직접 둠(Boot 기본 실행기 설정에 영향을 주지 않게. {@code DraftGenerationListener} 와 같은 방식)
 *   <li>큐가 차면 버리고 경고 로그·메트릭만 남김. 요청 스레드에서 대신 HTTP 를 부르지 않음(caller-runs 금지). 초안은 DB 에
 *       CONFIRMED·SENDING·다시 보내기 대기 요청으로 남아 회수됨
 *   <li>선점은 큐에서 꺼낸 뒤 worker 가 함. 큐 대기 시간은 lease·attempt 에 안 들어감
 *   <li>같은 초안은 큐에 하나만. 큐에 있는 동안에도 DB 에서는 회수 후보로 보여서, 막지 않으면 회수 주기마다 같은 초안이 큐를 채움. 실행을 시작하면 풀어서
 *       worker 가 멈춰도 lease 가 지나면 회수가 다시 넣을 수 있게 함(이미 실행 중인 시도와의 중복 호출은 선점 CAS 가 막음)
 * </ul>
 */
@Slf4j
@Component
public class DraftSendWorker {

  private static final long SHUTDOWN_WAIT_SECONDS = 10;

  private final DraftSender sender;
  private final DraftSendMetrics metrics;
  private final ThreadPoolExecutor executor;

  /** 큐에 있거나 실행 중인 작업 수. {@link #awaitIdle} 가 봄 */
  private final AtomicInteger pending = new AtomicInteger();

  /** 큐에서 기다리는 초안. 실행을 시작하면 뺌 */
  private final Set<UUID> queued = ConcurrentHashMap.newKeySet();

  DraftSendWorker(DraftSender sender, DraftSendMetrics metrics, NightingaleProperties props) {
    this.sender = sender;
    this.metrics = metrics;
    NightingaleProperties.Send settings = props.emr().send();
    int core = Math.max(1, settings.workerCoreSize());
    AtomicInteger sequence = new AtomicInteger();
    this.executor =
        new ThreadPoolExecutor(
            core,
            Math.max(core, settings.workerMaxSize()),
            60L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(Math.max(1, settings.queueCapacity())),
            runnable -> {
              Thread thread = new Thread(runnable, "emr-send-worker-" + sequence.incrementAndGet());
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
  }

  /** 큐에 넣음. 꽉 찼거나 종료 중이면 버림(DB 상태가 남아 회수됨) */
  Submission submit(SendTask task) {
    if (!queued.add(task.draftId())) {
      return Submission.ALREADY_QUEUED;
    }
    pending.incrementAndGet();
    try {
      executor.execute(() -> run(task));
      return Submission.QUEUED;
    } catch (RejectedExecutionException e) {
      queued.remove(task.draftId());
      pending.decrementAndGet();
      metrics.rejected();
      log.warn(
          "EMR send rejected, queue full or shutting down. Recovery will pick it up draftId={} kind={}",
          task.draftId(),
          task.kind());
      return Submission.REJECTED;
    }
  }

  private void run(SendTask task) {
    queued.remove(task.draftId());
    try {
      sender.send(task);
    } catch (RuntimeException e) {
      // - 선점 뒤에 터졌으면 SENDING 으로 남아 lease 가 지난 뒤 회수됨
      log.error("EMR send failed draftId={} kind={}", task.draftId(), task.kind(), e);
    } finally {
      pending.decrementAndGet();
    }
  }

  /**
   * 큐가 비고 실행 중인 전송이 모두 끝날 때까지 대기. 테스트가 mock 을 바꾸거나 DB 를 지우기 전에 호출
   *
   * @return 시간 안에 비었으면 true
   */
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

  /** {@link #submit} 결과 */
  enum Submission {
    /** 큐에 넣음 */
    QUEUED,
    /** 같은 초안이 이미 큐에 있어 넣지 않음 */
    ALREADY_QUEUED,
    /** 큐가 찼거나 종료 중이라 버림 */
    REJECTED
  }

  /** 종료 시 새 작업은 안 받고 진행 중인 전송은 제한시간까지 대기. 못 끝낸 건은 SENDING 으로 남아 다음 기동 때 회수됨 */
  @PreDestroy
  void shutdown() throws InterruptedException {
    executor.shutdown();
    if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
      log.warn("EMR send executor did not finish in {}s", SHUTDOWN_WAIT_SECONDS);
      executor.shutdownNow();
    }
  }
}
