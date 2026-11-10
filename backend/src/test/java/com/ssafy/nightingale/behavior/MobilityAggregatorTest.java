package com.ssafy.nightingale.behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.api.Assertions.withinPercentage;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 하루 집계(설계 6절 V1·V2·V4). 시뮬레이터 궤적과 같은 조건(σ 0.1 m, 1 Hz)으로 만든 위치를 넣는다. Docker 불필요.
 *
 * <ul>
 *   <li>V1 지표 정확도: 보행 속도 오차 ≤ 0.05 m/s, 거리 오차 ≤ 10 %
 *   <li>V2 정지 지터: 8시간 정지에서 이동 거리 &lt; 20 m
 *   <li>V4 데이터 부족: 유효 2시간이면 insufficient
 * </ul>
 */
class MobilityAggregatorTest {

  private static final Instant T0 = Instant.parse("2026-11-08T00:00:00Z");
  private static final LocalDate DAY = LocalDate.of(2026, 11, 8);
  private static final UUID DEVICE = UUID.randomUUID();
  private static final double SIGMA = 0.1;

  private final MobilityAggregator aggregator = new MobilityAggregator();

  @Test
  void walkingSpeedAndDistanceAreWithinTolerance() {
    // 10 m 직선을 1.0 m/s 로 24번(12번 왕복), 사이마다 30초 정지. 유효 분 수를 채우려고 뒤에 5시간 정지
    Random random = new Random(7);
    List<PositionSample> samples = new ArrayList<>();
    long t = 0;
    double x = 0;
    for (int rep = 0; rep < 24; rep++) {
      t = stop(samples, random, t, x, 30);
      double to = x == 0 ? 10 : 0;
      t = walk(samples, random, t, x, to, 1.0);
      x = to;
    }
    stop(samples, random, t, x, 5 * 3600);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.quality()).isEqualTo(MobilityQuality.OK);
    assertThat(m.gaitSegments())
        .as("직선 구간 수")
        .isGreaterThanOrEqualTo(MobilityAggregator.GAIT_MIN_SEGMENTS);
    assertThat(m.gaitSpeedMps()).as("보행 속도").isNotNull().isCloseTo(1.0, within(0.05));
    assertThat(m.totalDistanceM()).as("총 이동 거리").isCloseTo(24 * 10.0, withinPercentage(10));
    assertThat(m.sustainedWalkM()).as("연속 보행").isCloseTo(10.0, withinPercentage(15));
    assertThat(m.radiusM()).as("회전 반경: 대부분 양 끝에 머묾").isBetween(1.0, 6.0);
  }

  @Test
  void jitterWhileStandingStillDoesNotCountAsDistance() {
    Random random = new Random(3);
    List<PositionSample> samples = new ArrayList<>();
    stop(samples, random, 0, 4.0, 8 * 3600);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.quality()).isEqualTo(MobilityQuality.OK);
    assertThat(m.totalDistanceM()).isLessThan(20.0);
    assertThat(m.gaitSegments()).isZero();
    assertThat(m.gaitSpeedMps()).isNull();
  }

  @Test
  void twoHoursOfDataIsInsufficient() {
    Random random = new Random(5);
    List<PositionSample> samples = new ArrayList<>();
    long t = stop(samples, random, 0, 0, 3600);
    walk(samples, random, t, 0, 10, 1.0);
    stop(samples, random, t + 10, 10, 3600);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.validMin()).isLessThan(MobilityAggregator.MIN_VALID_MINUTES);
    assertThat(m.quality()).isEqualTo(MobilityQuality.INSUFFICIENT);
  }

  @Test
  void gapsLongerThanTenSecondsDoNotBecomeMovement() {
    // 0 m 에 있다가 60초 측정 공백 뒤 10 m 에 나타남. 공백은 이동으로 세지 않는다
    Random random = new Random(11);
    List<PositionSample> samples = new ArrayList<>();
    long t = stop(samples, random, 0, 0, 5 * 3600);
    stop(samples, random, t + 60, 10, 60);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.totalDistanceM()).isLessThan(2.0);
  }

  @Test
  void noSamplesGivesAnEmptyInsufficientDay() {
    DailyMobility m = aggregator.aggregate(DEVICE, null, DAY, List.of());

    assertThat(m.validMin()).isZero();
    assertThat(m.quality()).isEqualTo(MobilityQuality.INSUFFICIENT);
    assertThat(m.totalDistanceM()).isNull();
    assertThat(m.gaitSpeedMps()).isNull();
  }

  /** 정지: 저장 규칙대로 10초에 한 점(σ 잡음). 끝 시각(초)을 돌려준다 */
  private static long stop(
      List<PositionSample> out, Random random, long from, double x, long seconds) {
    for (long t = from; t < from + seconds; t += 10) {
      out.add(sample(t, x + random.nextGaussian() * SIGMA, random.nextGaussian() * SIGMA, random));
    }
    return from + seconds;
  }

  /** 직선 보행: 1초에 한 점(σ 잡음). 끝 시각(초)을 돌려준다 */
  private static long walk(
      List<PositionSample> out, Random random, long from, double x0, double x1, double speed) {
    long seconds = Math.round(Math.abs(x1 - x0) / speed);
    for (long t = from; t <= from + seconds; t++) {
      double progress = (double) (t - from) / seconds;
      double x = x0 + (x1 - x0) * progress;
      out.add(sample(t, x + random.nextGaussian() * SIGMA, random.nextGaussian() * SIGMA, random));
    }
    return from + seconds + 1;
  }

  private static PositionSample sample(long sec, double x, double y, Random random) {
    // 8 % 는 degraded(NLOS)로 표시해 valid 비율 조건도 지나게 한다
    return new PositionSample(
        T0.plusSeconds(sec),
        x,
        y,
        x < 5 ? "room-221-a" : "room-221-b",
        random.nextDouble() >= 0.08);
  }
}
