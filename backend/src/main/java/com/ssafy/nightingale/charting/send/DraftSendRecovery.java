package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 남은 전송 회수. 전용 스레드에서 {@code recovery-interval} 마다 후보를 찾아 worker 큐에 넣음. HTTP 호출·미리 선점은 하지 않음
 *
 * <ul>
 *   <li>CONFIRMED(커밋 뒤 큐에 못 들어갔거나 그 사이 종료) → 최초 전송
 *   <li>재시도 대기(next_send_at 지남) → 재시도. 불명 이력은 그대로
 *   <li>결과 미반영 SENDING(lease 지남) → 같은 키로 재전송. 선점할 때 불명 이력을 남김
 *   <li>다시 보내기 대기 요청(SEND_UNKNOWN) → 같은 키로 한 번 더. 상한을 보지 않음
 *   <li>상한에 닿은 SENDING 은 큐에 넣지 않고 여기서 종료(불명 이력이 있으면 SEND_UNKNOWN, 없으면 SEND_FAILED)
 * </ul>
 *
 * <p>여러 서버가 같은 후보를 읽어도 attempt CAS 에 성공한 worker 하나만 HTTP 호출. 외부 응답을 기다리지 않는 짧은 작업이지만 공용 스케줄러는 안
 * 씀(전송 부하가 위치·장치 감시를 밀지 않게)
 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "nightingale.emr.send",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class DraftSendRecovery {

  private final DraftSendStore store;
  private final DraftSendWorker worker;
  private final DraftSender sender;
  private final NightingaleProperties.Send settings;

  private ScheduledExecutorService scheduler;

  DraftSendRecovery(
      DraftSendStore store,
      DraftSendWorker worker,
      DraftSender sender,
      NightingaleProperties props) {
    this.store = store;
    this.worker = worker;
    this.sender = sender;
    this.settings = props.emr().send();
  }

  @PostConstruct
  void start() {
    Duration interval = settings.recoveryInterval();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("emr-send-recovery").factory());
    scheduler.scheduleWithFixedDelay(
        this::recoverNow, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    log.info("EMR send recovery every {} lease={}", interval, settings.lease());
  }

  @PreDestroy
  void stop() {
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
  }

  void recoverNow() {
    try {
      int handled = recover();
      if (handled > 0) {
        log.info("EMR send recovery handled={}", handled);
      }
    } catch (RuntimeException e) {
      log.error("EMR send recovery failed", e);
    }
  }

  /**
   * 후보를 한 번 훑음. 후보는 종류와 상관없이 처리 예정 시각 순서. 큐가 차면 이번 회차는 멈추고 남은 후보는 다음 회차에 같은 순서로 다시 읽음(오래 기다린 것부터라
   * 밀리지 않음)
   *
   * @return 큐에 새로 넣거나 끝낸 후보 수. 이미 큐에 있던 것은 세지 않음
   */
  public synchronized int recover() {
    int handled = 0;
    for (DraftSendStore.Candidate candidate :
        store.findCandidates(settings.lease(), settings.recoveryBatchSize())) {
      // - 상한 종료는 자동 재시도(RETRY·STALE)만. 다시 보내기(MANUAL)는 상한을 넘겨도 보냄
      boolean automaticRetry =
          candidate.kind() == SendTask.Kind.RETRY || candidate.kind() == SendTask.Kind.STALE;
      if (automaticRetry && candidate.attempt() >= settings.maxAttempts()) {
        sender.finishExhausted(candidate.draftId(), candidate.attempt());
        handled++;
        continue;
      }
      DraftSendWorker.Submission submission =
          worker.submit(new SendTask(candidate.draftId(), candidate.kind(), candidate.attempt()));
      if (submission == DraftSendWorker.Submission.REJECTED) {
        break;
      }
      if (submission == DraftSendWorker.Submission.QUEUED) {
        handled++;
      }
    }
    return handled;
  }
}
