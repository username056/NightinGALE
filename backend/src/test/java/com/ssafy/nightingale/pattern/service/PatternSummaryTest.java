package com.ssafy.nightingale.pattern.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import org.junit.jupiter.api.Test;

/** 카드 문구 한 줄. 단위별 자릿수, 평소 값 없음, 회복, 이름 바꾸기. Docker 불필요. */
class PatternSummaryTest {

  @Test
  void gaitSpeedUsesTwoDecimals() {
    assertThat(PatternSummary.of(PatternItem.GAIT_SPEED, PatternLevel.CHANGE, 0.92, 0.71, "m/s", 3))
        .isEqualTo("보행 속도 0.92 → 0.71 m/s, 3일째");
  }

  @Test
  void longDistancesAreWholeMetersAndShortOnesKeepOneDecimal() {
    assertThat(PatternSummary.of("총 이동 거리", PatternLevel.WATCH, 420.4, 180.0, "m", 2))
        .isEqualTo("총 이동 거리 420 → 180 m, 2일째");
    assertThat(PatternSummary.of("활동 반경", PatternLevel.CHANGE, 3.12, 1.38, "m", 3))
        .isEqualTo("활동 반경 3.1 → 1.4 m, 3일째");
    assertThat(PatternSummary.of("연속 보행 거리", PatternLevel.CHANGE, 25.0, 9.2, "m", 2))
        .as("두 숫자는 큰 쪽 기준으로 같은 자릿수")
        .isEqualTo("연속 보행 거리 25 → 9 m, 2일째");
  }

  @Test
  void withoutBaselineOnlyTheCurrentValueIsShown() {
    assertThat(PatternSummary.of(PatternItem.GAIT_SPEED, PatternLevel.WATCH, null, 0.71, "m/s", 1))
        .isEqualTo("보행 속도 0.71 m/s, 1일째");
  }

  @Test
  void recoveredSaysOnlyRecovered() {
    assertThat(
            PatternSummary.of(PatternItem.ACTIVITY_RANGE, PatternLevel.RECOVERED, 3.1, 3.0, "m", 1))
        .isEqualTo("활동 반경 회복");
  }
}
