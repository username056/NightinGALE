package com.ssafy.nightingale.charting.send;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.event.TransactionalEventListener;

/** 커밋 뒤 실제로 전달된 SEND_UNKNOWN 이벤트 수집. 다른 스레드(worker)에서 발행된 것도 포함 */
@TestConfiguration(proxyBeanMethods = false)
public class DraftSendEventRecorder {

  @Bean
  UnknownSends unknownSends() {
    return new UnknownSends();
  }

  static class UnknownSends {

    private final List<DraftSendUnknownEvent> events = new CopyOnWriteArrayList<>();

    @TransactionalEventListener
    public void on(DraftSendUnknownEvent event) {
      events.add(event);
    }

    List<DraftSendUnknownEvent> of(UUID draftId) {
      return events.stream().filter(event -> event.draftId().equals(draftId)).toList();
    }
  }
}
