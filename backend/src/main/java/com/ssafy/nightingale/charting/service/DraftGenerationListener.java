package com.ssafy.nightingale.charting.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** 커밋된 접수만 전용 큐에 제출. 누락되면 DB 회수가 찾는다. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
    prefix = "nightingale.charting.draft-generation",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class DraftGenerationListener {
  private final DraftGenerationQueue queue;

  @TransactionalEventListener
  public void on(CaptureAcceptedEvent event) {
    queue.submitGenerate(event.captureId());
  }
}
