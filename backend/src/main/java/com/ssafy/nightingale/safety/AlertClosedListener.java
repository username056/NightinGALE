package com.ssafy.nightingale.safety;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 경보 종료가 커밋된 뒤 최신 행을 읽어 병동 실시간 통로에 한 번 알린다. */
@Slf4j
@Component
@RequiredArgsConstructor
class AlertClosedListener {

  private final AlertRealtimeReader reader;
  private final AlertRealtimeNotifier notifier;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void on(AlertClosedEvent event) {
    try {
      reader.find(event.alertId()).ifPresentOrElse(notifier::publishUpdated, () -> missing(event));
    } catch (RuntimeException e) {
      // 경보 종료는 이미 커밋됐다. 알림 실패가 API 성공을 뒤집지 않도록 로그만 남긴다.
      log.error("closed alert realtime handling failed alertId={}", event.alertId(), e);
    }
  }

  private void missing(AlertClosedEvent event) {
    log.warn("closed alert disappeared before realtime publish alertId={}", event.alertId());
  }
}
