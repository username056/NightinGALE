package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.service.CaptureAcceptedEvent;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 커밋 뒤 실제로 전달된 접수 이벤트를 모은다. #319 리스너와 같은 방식(AFTER_COMMIT)으로 받으므로 롤백된 접수는 남지 않는다. 다른 스레드에서 발행된 이벤트도
 * 모인다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class CaptureEventRecorder {

  @Bean
  AcceptedCaptures acceptedCaptures() {
    return new AcceptedCaptures();
  }

  static class AcceptedCaptures {

    private final List<UUID> captureIds = new CopyOnWriteArrayList<>();

    @TransactionalEventListener
    public void on(CaptureAcceptedEvent event) {
      captureIds.add(event.captureId());
    }

    long count(UUID captureId) {
      return captureIds.stream().filter(captureId::equals).count();
    }

    int total() {
      return captureIds.size();
    }
  }
}
