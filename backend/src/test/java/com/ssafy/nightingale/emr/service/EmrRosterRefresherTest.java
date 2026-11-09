package com.ssafy.nightingale.emr.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 30초 갱신 스케줄러: 설정한 간격마다 메모리에 있는 병동을 다시 읽고, 첫 실행은 한 간격 뒤이며, 멈추면 더 읽지 않는다. Docker 불필요. */
class EmrRosterRefresherTest {

  private static final Duration INTERVAL = Duration.ofMillis(100);

  private final CountingEmr emr = new CountingEmr();
  private final EmrPatientService service = new EmrPatientService(emr, new SilentPublisher());
  private final EmrRosterRefresher refresher =
      new EmrRosterRefresher(
          service, new EmrStaffService(mock(EmrStaffClient.class)), props(INTERVAL));

  @Test
  void readsEveryWardInMemoryAtTheConfiguredInterval() throws Exception {
    service.refresh("ward-3", Instant.parse("2026-11-03T01:00:00Z"));
    int before = emr.listCalls.get();

    long startedAt = System.nanoTime();
    refresher.start();
    try {
      Thread.sleep(INTERVAL.toMillis() / 2);
      assertThat(emr.listCalls.get()).as("첫 실행은 한 간격 뒤").isEqualTo(before);

      awaitCalls(before + 3);
      long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
      assertThat(emr.listCalls.get()).isGreaterThanOrEqualTo(before + 3);
      assertThat(elapsed)
          .as("3번 읽는 데 간격 3개 이상 걸린다")
          .isGreaterThanOrEqualTo(3 * INTERVAL.toMillis());
    } finally {
      refresher.stop();
    }

    int afterStop = emr.listCalls.get();
    Thread.sleep(3 * INTERVAL.toMillis());
    assertThat(emr.listCalls.get()).as("멈춘 뒤에는 읽지 않는다").isEqualTo(afterStop);
  }

  @Test
  void refreshAllCountsWardsWhoseRosterChanged() {
    Instant t0 = Instant.parse("2026-11-03T01:00:00Z");
    service.refresh("ward-3", t0);
    assertThat(refresher.refreshAll(t0.plusSeconds(30))).isEqualTo(0);

    emr.bedNo = 2;
    assertThat(refresher.refreshAll(t0.plusSeconds(60))).isEqualTo(1);
  }

  private void awaitCalls(int count) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (emr.listCalls.get() < count && System.nanoTime() < deadline) {
      Thread.sleep(10);
    }
  }

  private static NightingaleProperties props(Duration refreshInterval) {
    return new NightingaleProperties(
        null,
        null,
        null,
        new NightingaleProperties.Emr(null, Duration.ofSeconds(3), null, refreshInterval, null),
        null,
        null,
        null,
        null);
  }

  /** 보내는 메시지를 버리는 가짜 통로. 여기서는 호출 주기만 본다. */
  private static final class SilentPublisher implements RealtimePublisher {
    @Override
    public void broadcast(String wardId, String type, Object payload) {}

    @Override
    public long currentSeq(String wardId) {
      return 0;
    }
  }

  /** 호출 횟수만 세는 가짜 EMR. 환자 한 명의 침상(bedNo)을 바꿔 변경을 흉내 낸다. */
  private static final class CountingEmr implements EmrPatientClient {
    final AtomicInteger listCalls = new AtomicInteger();
    volatile int bedNo = 1;

    @Override
    public List<EmrPatient> listAdmitted(String wardId) {
      listCalls.incrementAndGet();
      return List.of(
          new EmrPatient(
              "P-0001",
              wardId,
              "환자",
              LocalDate.of(1941, 3, 2),
              "F",
              "305호",
              bedNo,
              false,
              "알츠하이머 치매",
              LocalDate.of(2026, 10, 1),
              EmrPatientStatus.ADMITTED,
              Instant.parse("2026-11-03T00:00:00Z")));
    }

    @Override
    public Optional<EmrPatient> find(String emrPatientId) {
      return Optional.empty();
    }
  }
}
