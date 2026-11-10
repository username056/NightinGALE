package com.ssafy.nightingale.pattern.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternQuality;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** 환자·항목별 마지막 판정 메모리. 덮어쓰기, 병동별·정렬, 회복은 받은 날만. Docker 불필요. */
class PatternStatesTest {

  private static final LocalDate DAY = LocalDate.of(2026, 11, 10);

  private final PatternStates states = new PatternStates();

  @Test
  void theLaterFindingForTheSamePatientAndItemWins() {
    states.put("ward-3", finding("P-1", PatternItem.GAIT_SPEED, PatternLevel.WATCH), DAY);
    states.put("ward-3", finding("P-1", PatternItem.GAIT_SPEED, PatternLevel.CHANGE), DAY);
    states.put("ward-3", finding("P-1", PatternItem.ACTIVITY_RANGE, PatternLevel.WATCH), DAY);

    assertThat(states.byWard("ward-3", DAY))
        .extracting(PatternFinding::item, PatternFinding::level)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(PatternItem.GAIT_SPEED, PatternLevel.CHANGE),
            org.assertj.core.groups.Tuple.tuple(PatternItem.ACTIVITY_RANGE, PatternLevel.WATCH));
  }

  @Test
  void byWardKeepsOnlyThatWardSortedByPatientThenItem() {
    states.put("ward-3", finding("P-2", PatternItem.GAIT_SPEED, PatternLevel.WATCH), DAY);
    states.put("ward-3", finding("P-1", PatternItem.ACTIVITY_RANGE, PatternLevel.WATCH), DAY);
    states.put("ward-3", finding("P-1", PatternItem.GAIT_SPEED, PatternLevel.WATCH), DAY);
    states.put("ward-2", finding("P-9", PatternItem.GAIT_SPEED, PatternLevel.CHANGE), DAY);

    assertThat(states.byWard("ward-3", DAY))
        .extracting(f -> f.emrPatientId() + ":" + f.item())
        .containsExactly("P-1:GAIT_SPEED", "P-1:ACTIVITY_RANGE", "P-2:GAIT_SPEED");
    assertThat(states.byWard("ward-2", DAY))
        .extracting(PatternFinding::emrPatientId)
        .containsExactly("P-9");
    assertThat(states.byWard("ward-9", DAY)).isEmpty();
  }

  /** 새벽 판정은 전날 데이터(judgedFor = 어제)라 받은 날로 센다. 주의·변화는 다음 판정까지 남는다 */
  @Test
  void recoveredShowsOnlyOnTheDayItWasReceived() {
    states.put("ward-3", finding("P-1", PatternItem.GAIT_SPEED, PatternLevel.RECOVERED), DAY);
    states.put("ward-3", finding("P-1", PatternItem.ACTIVITY_RANGE, PatternLevel.CHANGE), DAY);

    assertThat(states.byWard("ward-3", DAY))
        .extracting(PatternFinding::level)
        .containsExactly(PatternLevel.RECOVERED, PatternLevel.CHANGE);
    assertThat(states.byWard("ward-3", DAY.plusDays(1)))
        .extracting(PatternFinding::level)
        .containsExactly(PatternLevel.CHANGE);
  }

  private static PatternFinding finding(String patient, PatternItem item, PatternLevel level) {
    return new PatternFinding(
        patient,
        patient + "-" + item + "-" + level,
        item,
        level,
        1.0,
        0.8,
        "m/s",
        DAY.minusDays(3),
        3,
        PatternQuality.OK,
        DAY.minusDays(1),
        "문구",
        false);
  }
}
