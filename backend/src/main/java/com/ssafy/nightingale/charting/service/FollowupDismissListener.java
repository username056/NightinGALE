package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.safety.AlertDismissedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 낙상 아님으로 닫힌 경보의 후속 기록을 경보 확인 트랜잭션 안에서 지운다(동기 리스너라 같은 트랜잭션) */
@Slf4j
@Component
@RequiredArgsConstructor
class FollowupDismissListener {

  private final DraftDiscardService discardService;

  @EventListener
  public void on(AlertDismissedEvent event) {
    int removed = discardService.discardFollowupsOf(event.alertId(), event.staffId());
    if (removed > 0) {
      log.info("Follow-ups discarded with NOT_FALL alertId={} count={}", event.alertId(), removed);
    }
  }
}
