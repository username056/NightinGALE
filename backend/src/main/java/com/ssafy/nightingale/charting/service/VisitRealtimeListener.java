package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 방문 변경이 커밋된 뒤 방문 간호사 병동으로 {@code visit.changed} 를 보낸다 */
@Slf4j
@Component
@RequiredArgsConstructor
class VisitRealtimeListener {

  private final RealtimePublisher realtimePublisher;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void on(VisitChangedEvent event) {
    if (event.wardId() == null || event.wardId().isBlank()) {
      log.warn("visit has no ward, skipping realtime visitId={}", event.payload().id());
      return;
    }
    try {
      realtimePublisher.broadcast(
          event.wardId(), ChartingMessageTypes.VISIT_CHANGED, event.payload());
    } catch (RuntimeException e) {
      // 방문은 이미 커밋됐다. 알림 실패가 API 성공을 뒤집지 않게 로그만 남긴다
      log.error("visit realtime publish failed visitId={}", event.payload().id(), e);
    }
  }
}
