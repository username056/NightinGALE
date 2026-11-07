package com.ssafy.nightingale.charting.send;

import com.ssafy.nightingale.charting.service.DraftConfirmedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 확정·다시 보내기 커밋 → 전송 시작. AFTER_COMMIT 리스너는 요청 스레드에서 돌아서 draftId 만 worker 큐에 넣고 바로 반환(응답이 EMR 을 기다리지
 * 않음). 롤백된 요청은 오지 않음
 */
@Component
@ConditionalOnProperty(
    prefix = "nightingale.emr.send",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
class DraftSendListener {

  private final DraftSendWorker worker;

  @TransactionalEventListener
  public void on(DraftConfirmedEvent event) {
    worker.submit(SendTask.initial(event.draftId()));
  }

  /** 다시 보내기 요청 커밋 → 큐. 못 넣으면 회수가 요청 시각으로 찾음 */
  @TransactionalEventListener
  public void on(DraftResendRequestedEvent event) {
    worker.submit(SendTask.manual(event.draftId()));
  }
}
