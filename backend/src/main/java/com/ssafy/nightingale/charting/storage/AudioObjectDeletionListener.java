package com.ssafy.nightingale.charting.storage;

import com.ssafy.nightingale.charting.service.DraftDiscardedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** AFTER_COMMIT은 요청 스레드에서 실행되므로 RustFS를 호출하지 않고 worker 큐에만 넣는다. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
class AudioObjectDeletionListener {

  private final AudioObjectDeletionWorker worker;

  @TransactionalEventListener
  public void on(DraftDiscardedEvent event) {
    worker.submit(event.audioAssetId());
  }
}
