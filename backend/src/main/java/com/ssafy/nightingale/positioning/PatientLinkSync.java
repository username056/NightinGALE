package com.ssafy.nightingale.positioning;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 추적 중인 태그의 환자 연결을 1초마다 DB 와 맞춘다({@link PositionIngestService#syncPatientLinks}). 연결·해제는 다른
 * 도메인(patient)의 API 에서 일어나고 서버 안으로 알리는 신호가 없어, 위치 쪽이 주기적으로 읽는다. 쿼리는 1초에 하나(IN)라 가볍고, 반영은 최대 1초 늦는다.
 *
 * <p>stale·unknown 판단({@link PositionStateMonitor})과 같은 공용 스케줄러 스레드를 쓴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PatientLinkSync {

  private final PositionIngestService ingestService;

  @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
  void syncNow() {
    try {
      int changed = ingestService.syncPatientLinks(Instant.now());
      if (changed > 0) {
        log.debug("patient links synced, changed={}", changed);
      }
    } catch (RuntimeException e) {
      log.error("patient link sync failed", e);
    }
  }
}
