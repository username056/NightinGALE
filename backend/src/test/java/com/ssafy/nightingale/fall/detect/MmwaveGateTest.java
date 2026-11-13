package com.ssafy.nightingale.fall.detect;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** mmWave 확인: 가속도 낙상 뒤 사람 있음 → 없음이어야 확인. Docker 불필요 */
class MmwaveGateTest {

  private static final Instant FALL = Instant.parse("2026-11-11T05:00:10Z");
  private static final String SENSOR = "a-c4001";

  @Test
  void dropAfterTheFallConfirms() {
    MmwaveGate gate = gate(FALL.plusSeconds(4));
    gate.record(SENSOR, true, List.of(), FALL.minusSeconds(3));
    gate.record(SENSOR, false, List.of(new MmwaveGate.Change(500, false)), FALL.plusSeconds(3));

    FallConfirm.Decision decision = gate.check(alarm());

    assertThat(decision.state()).isEqualTo(FallConfirm.State.CONFIRMED);
    assertThat(decision.radar())
        .containsEntry("sensorId", SENSOR)
        .containsEntry("absentAt", FALL.plusMillis(2500).toString())
        .containsEntry("afterFallMs", 2500L);
  }

  @Test
  void alreadyAbsentIsNotAConfirmation() {
    MmwaveGate gate = gate(FALL.plusSeconds(4));
    // 첫 보고부터 0. 바뀜이 아니다
    gate.record(SENSOR, false, List.of(new MmwaveGate.Change(0, false)), FALL.minusSeconds(1));
    gate.record(SENSOR, false, List.of(), FALL.plusSeconds(3));

    assertThat(gate.check(alarm()).state()).isEqualTo(FallConfirm.State.WAITING);
  }

  @Test
  void stillPresentWaitsThenExpires() {
    MmwaveGate waiting = gate(FALL.plusSeconds(14));
    waiting.record(SENSOR, true, List.of(), FALL.plusSeconds(3));
    assertThat(waiting.check(alarm()).state()).isEqualTo(FallConfirm.State.WAITING);

    // 확인 창 10초 + 5초 더 지나면 버림
    MmwaveGate late = gate(FALL.plusSeconds(16));
    late.record(SENSOR, true, List.of(), FALL.plusSeconds(3));
    assertThat(late.check(alarm()).state()).isEqualTo(FallConfirm.State.EXPIRED);
  }

  @Test
  void dropTooEarlyOrTooLateDoesNotCount() {
    MmwaveGate gate = gate(FALL.plusSeconds(30));
    gate.record(SENSOR, true, List.of(), FALL.minusSeconds(20));
    // 낙상 6초 전(앞 5초 밖)에 0, 다시 1
    gate.record(
        SENSOR,
        true,
        List.of(new MmwaveGate.Change(1000, false), new MmwaveGate.Change(500, true)),
        FALL.minusSeconds(5));
    // 낙상 11초 뒤(뒤 10초 밖)에 0
    gate.record(SENSOR, false, List.of(new MmwaveGate.Change(0, false)), FALL.plusSeconds(11));

    assertThat(gate.check(alarm()).state()).isEqualTo(FallConfirm.State.EXPIRED);
  }

  @Test
  void dropShortlyBeforeTheWindowEndCounts() {
    // 창 끝은 충격보다 늦게 찍히므로 창 끝 2초 앞의 바뀜도 인정
    MmwaveGate gate = gate(FALL);
    gate.record(SENSOR, true, List.of(), FALL.minusSeconds(4));
    gate.record(SENSOR, false, List.of(new MmwaveGate.Change(0, false)), FALL.minusSeconds(2));

    assertThat(gate.check(alarm()).radar()).containsEntry("afterFallMs", -2000L);
  }

  @Test
  void gateOffConfirmsWithoutRadar() {
    MmwaveGate gate = new MmwaveGate(FallTestData.mmwave(false), clock(FALL));

    FallConfirm.Decision decision = gate.check(alarm());

    assertThat(decision.state()).isEqualTo(FallConfirm.State.CONFIRMED);
    assertThat(decision.radar()).isNull();
  }

  private static MmwaveGate gate(Instant now) {
    return new MmwaveGate(FallTestData.mmwave(true), clock(now));
  }

  private static Clock clock(Instant now) {
    return Clock.fixed(now, ZoneOffset.UTC);
  }

  private static FallAlarm alarm() {
    return new FallAlarm(
        null,
        "tag:b1:110",
        FALL,
        FALL,
        ClockBasis.SERVER,
        1,
        0.95,
        FallTestData.score(0.95),
        List.of(),
        null,
        null);
  }
}
