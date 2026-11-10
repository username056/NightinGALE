package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.VisitProperties;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 1분마다 최대 방문 시간이 지난 열린 방문을 닫는다. 앱이 꺼지거나 종료 요청이 사라져도 방문이 끝나게 한다 */
@Slf4j
@Component
@RequiredArgsConstructor
class VisitTimeoutJob {

  private final VisitService visitService;
  private final VisitProperties props;

  @Scheduled(initialDelay = 60, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  void tick() {
    if (!props.timeoutCheckEnabled()) {
      return;
    }
    try {
      visitService.closeExpired(Instant.now());
    } catch (RuntimeException e) {
      log.error("visit timeout check failed", e);
    }
  }
}
