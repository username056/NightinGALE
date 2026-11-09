package com.ssafy.nightingale.emr.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.dto.EmrRefreshResult;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 메모리에 둔 병동 명단(환자·직원)을 주기적으로 EMR 에서 다시 읽는다(EMR-03). 간격은 {@code nightingale.emr.refresh-interval}(기본
 * 30초). 환자 명단 비교와 {@code patient.changed} 전송은 {@link EmrPatientService#refresh} 가, 직원 명단은 {@link
 * EmrStaffService#refreshAll} 이 한다. 시연에서 바로 다시 읽고 싶으면 API-11({@code dev.DevEmrController}).
 *
 * <p>Spring 공용 스케줄러(스레드 1개, 장치 연결 상태 확인이 5초마다 씀)를 빌리지 않고 전용 스레드 하나를 둔다. EMR 응답이 타임아웃(3초)까지 늦어도 다른
 * 주기 작업이 밀리지 않는다. 첫 실행은 켜진 뒤 한 간격 뒤이고, 서버를 내릴 때 같이 멈춘다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EmrRosterRefresher {

  private final EmrPatientService emrPatientService;
  private final EmrStaffService emrStaffService;
  private final NightingaleProperties props;

  private ScheduledExecutorService scheduler;

  @PostConstruct
  void start() {
    Duration interval = props.emr().refreshInterval();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofVirtual().name("emr-roster-refresh").factory());
    scheduler.scheduleWithFixedDelay(
        this::refreshNow, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    log.info("EMR roster refresh every {}", interval);
  }

  @PreDestroy
  void stop() {
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
  }

  void refreshNow() {
    try {
      refreshAll(Instant.now());
    } catch (RuntimeException e) {
      log.error("EMR roster refresh failed", e);
    }
  }

  /**
   * {@code now} 를 읽은 시각으로 해서 캐시된 병동 전부를 다시 읽는다.
   *
   * @return 바뀐 환자가 있던 병동 수
   */
  synchronized int refreshAll(Instant now) {
    emrStaffService.refreshAll();
    List<EmrRefreshResult> results = emrPatientService.refreshAll(now);
    int changedWards = (int) results.stream().filter(EmrRefreshResult::changed).count();
    if (changedWards > 0) {
      log.debug("EMR roster refreshed wards={} changed={}", results.size(), changedWards);
    }
    return changedWards;
  }
}
