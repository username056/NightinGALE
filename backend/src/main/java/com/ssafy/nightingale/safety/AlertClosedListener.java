package com.ssafy.nightingale.safety;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 경보 종료·도착·현장 확인 근거 변경이 커밋된 뒤 최신 행을 읽어 병동 실시간 통로에 한 번 알린다. */
@Slf4j
@Component
@RequiredArgsConstructor
class AlertClosedListener {

  private final AlertRealtimeReader reader;
  private final AlertRealtimeNotifier notifier;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void on(AlertClosedEvent event) {
    publish(event.alertId());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void on(AlertUpdatedEvent event) {
    publish(event.alertId());
  }

  private void publish(UUID alertId) {
    try {
      reader.find(alertId).ifPresentOrElse(notifier::publishUpdated, () -> missing(alertId));
    } catch (RuntimeException e) {
      // 변경은 이미 커밋됐다. 알림 실패가 API 성공을 뒤집지 않도록 로그만 남긴다.
      log.error("alert realtime handling failed alertId={}", alertId, e);
    }
  }

  private void missing(UUID alertId) {
    log.warn("alert disappeared before realtime publish alertId={}", alertId);
  }
}
