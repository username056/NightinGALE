package com.ssafy.nightingale.fall.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 게이트웨이 시계가 맞지 않을 때 부팅별 시각 변환값: 전송 지연이 가장 짧았던 묶음 기준. Docker 불필요 */
class TagClockTest {

  private static final UUID TAG = UUID.randomUUID();

  private final TagClock clock = new TagClock();

  @Test
  void lateBatchDoesNotShiftTheClock() {
    assertThat(clock.serverOffset(TAG, "b1", 1_000)).isEqualTo(1_000);

    // Wi-Fi 끊김으로 10초 묵혔다 온 묶음: 변환값이 10초 커 보이지만 쓰지 않음
    assertThat(clock.serverOffset(TAG, "b1", 11_000)).isEqualTo(1_000);
  }

  @Test
  void lateFirstBatchIsCorrectedByALaterOnTimeBatch() {
    // 켜질 때 Wi-Fi 가 없어 첫 묶음부터 늦게 옴
    assertThat(clock.serverOffset(TAG, "b1", 9_000)).isEqualTo(9_000);

    assertThat(clock.serverOffset(TAG, "b1", 1_050)).isEqualTo(1_050);
  }

  @Test
  void eachBootHasItsOwnClock() {
    clock.serverOffset(TAG, "b1", 1_000);

    assertThat(clock.serverOffset(TAG, "b2", 500_000)).isEqualTo(500_000);
  }
}
