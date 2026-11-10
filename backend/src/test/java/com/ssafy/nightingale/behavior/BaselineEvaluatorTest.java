package com.ssafy.nightingale.behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 기준선 판정(설계 6절 V3·V4). 정상 14일 뒤 11일째부터 떨어지는 시나리오에서 변화 시작일이 맞고, 변화 전에는 오경보가 없어야 한다. Docker 불필요. */
class BaselineEvaluatorTest {

  private static final LocalDate D1 = LocalDate.of(2026, 10, 20);
  private static final UUID DEVICE = UUID.randomUUID();

  private final BaselineEvaluator evaluator = new BaselineEvaluator(2.5);

  @Test
  void noFindingWhileBaselineIsStillLearning() {
    List<DailyMobility> history = normalDays(6);

    assertThat(evaluator.evaluateGait(history, normal(7), null)).isEmpty();
    assertThat(evaluator.evaluateActivity(history, normal(7), null)).isEmpty();
  }

  @Test
  void thirteenNormalDaysRaiseNothing() {
    List<DailyMobility> history = new ArrayList<>();
    for (int day = 1; day <= 13; day++) {
      DailyMobility today = normal(day);
      if (day >= 8) {
        assertThat(evaluator.evaluateGait(history, today, null)).as("day %d gait", day).isEmpty();
        assertThat(evaluator.evaluateActivity(history, today, null))
            .as("day %d activity", day)
            .isEmpty();
      }
      history.add(today);
    }
  }

  @Test
  void suddenDropOnDay11IsAChangeAndCusumFindsTheStartByDay13() {
    List<DailyMobility> history = normalDays(10);
    LocalDate day11 = D1.plusDays(10);

    Optional<FindingDraft> first = evaluator.evaluateGait(history, declined(11), null);
    assertThat(first).isPresent();
    assertThat(first.get().level()).isEqualTo(FindingLevel.CHANGE);
    assertThat(first.get().rules()).contains("R1").contains("R4");
    assertThat(first.get().baselineDays()).isEqualTo(10);
    assertThat(first.get().baselineMean())
        .isCloseTo(0.90, org.assertj.core.data.Offset.offset(0.02));

    history.add(declined(11));
    history.add(declined(12));
    Optional<FindingDraft> third = evaluator.evaluateGait(history, declined(13), day11);
    assertThat(third).isPresent();
    assertThat(third.get().rules()).contains("R1").contains("R3");
    assertThat(third.get().changePoint()).as("CUSUM 변화 시작일").isEqualTo(day11);
    assertThat(third.get().baselineDays()).as("변화 기간은 기준선에서 뺌").isEqualTo(10);
  }

  @Test
  void gradualDeclineOverAWeekIsCaughtByTheCumulativeRule() {
    // 0.90 에서 하루 0.017 씩: 최근 7일(6단계) 누적 0.10 → R2 변화
    List<DailyMobility> history = normalDays(7);
    double speed = 0.90;
    for (int day = 8; day <= 13; day++) {
      speed -= 0.017;
      history.add(row(day, speed, 650));
    }
    speed -= 0.017;

    Optional<FindingDraft> finding = evaluator.evaluateGait(history, row(14, speed, 650), null);

    assertThat(finding).isPresent();
    assertThat(finding.get().rules()).contains("R2");
    assertThat(finding.get().cum7()).isGreaterThanOrEqualTo(BaselineEvaluator.CUM7_CHANGE_MPS);
    assertThat(finding.get().level()).isEqualTo(FindingLevel.CHANGE);
  }

  @Test
  void insufficientDayIsNotJudged() {
    List<DailyMobility> history = normalDays(10);
    DailyMobility shortDay =
        new DailyMobility(
            DEVICE,
            "P-0001",
            D1.plusDays(10),
            0.50,
            0.1,
            12,
            10.0,
            120.0,
            2.0,
            1,
            120,
            MobilityQuality.INSUFFICIENT);

    assertThat(evaluator.evaluateGait(history, shortDay, D1.plusDays(9))).isEmpty();
    assertThat(evaluator.evaluateActivity(history, shortDay, D1.plusDays(9))).isEmpty();
  }

  @Test
  void returningToBaselineClosesAnOpenEpisode() {
    List<DailyMobility> history = normalDays(10);
    history.add(declined(11));

    Optional<FindingDraft> finding = evaluator.evaluateGait(history, normal(12), D1.plusDays(10));

    assertThat(finding).isPresent();
    assertThat(finding.get().level()).isEqualTo(FindingLevel.RECOVERED);
    assertThat(evaluator.evaluateGait(history, normal(12), null))
        .as("열린 변화가 없으면 아무것도 없음")
        .isEmpty();
  }

  @Test
  void activityDropIsReportedWithTheMetricThatFell() {
    List<DailyMobility> history = normalDays(10);
    // 이동 거리만 −40 %. 속도·반경·연속 보행은 평소 그대로
    DailyMobility today =
        new DailyMobility(
            DEVICE,
            "P-0001",
            D1.plusDays(10),
            0.90,
            0.12,
            24,
            25.0,
            390.0,
            4.5,
            3,
            600,
            MobilityQuality.OK);

    Optional<FindingDraft> activity = evaluator.evaluateActivity(history, today, null);
    Optional<FindingDraft> gait = evaluator.evaluateGait(history, today, null);

    assertThat(gait).isEmpty();
    assertThat(activity).isPresent();
    assertThat(activity.get().level()).isEqualTo(FindingLevel.CHANGE);
    assertThat(activity.get().rules()).contains("R1:total_distance");
    assertThat(activity.get().rules()).noneMatch(r -> r.endsWith(":radius"));
    assertThat(activity.get().currentValue()).isEqualTo(390.0);
    assertThat(activity.get().evidence())
        .containsKeys("total_distance", "radius", "sustained_walk");
  }

  /** 정상 {@code n}일(1일째부터) */
  private static List<DailyMobility> normalDays(int n) {
    List<DailyMobility> out = new ArrayList<>();
    for (int day = 1; day <= n; day++) {
      out.add(normal(day));
    }
    return out;
  }

  /** 정상 하루: 속도 0.90 ± 0.02(번갈아), 거리 650 ± 30 */
  private static DailyMobility normal(int day) {
    double sign = day % 2 == 0 ? 1 : -1;
    return row(day, 0.90 + sign * 0.02, 650 + sign * 30);
  }

  /** 떨어진 하루: 속도 −20 %, 거리 −30 % */
  private static DailyMobility declined(int day) {
    return row(day, 0.72, 455);
  }

  private static DailyMobility row(int day, double speed, double distance) {
    return new DailyMobility(
        DEVICE,
        "P-0001",
        D1.plusDays(day - 1L),
        speed,
        0.12,
        24,
        distance / 26,
        distance,
        distance / 145,
        3,
        600,
        MobilityQuality.OK);
  }
}
