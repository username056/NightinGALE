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
 *   <li>V4 데이터 부족: 위치가 없는 날만 insufficient. 위치가 있는 시간이 짧아도 판정한다
 *   <li>직선 부분: 꺾이거나 되돌아온 이동도 그 안의 직선 부분으로 속도를 낸다. 2.4 m 미만은 쓰지 않고, 5개 미만이면 속도가 없다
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
    // 10 m 직선을 1.0 m/s 로 24번(12번 왕복), 사이마다 30초 정지. 뒤에 5시간 정지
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
  void shortWearingTimeIsStillOk() {
    // 위치가 2시간뿐이어도 그날은 ok 다. 위치가 있는 시간은 조건이 아니다
    Random random = new Random(5);
    List<PositionSample> samples = new ArrayList<>();
    long t = stop(samples, random, 0, 0, 3600);
    walk(samples, random, t, 0, 10, 1.0);
    stop(samples, random, t + 10, 10, 3600);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.validMin()).isLessThan(240);
    assertThat(m.quality()).isEqualTo(MobilityQuality.OK);
  }

  @Test
  void straightPartsOfATurningWalkGiveSpeed() {
    // 6 m 를 걷다가 멈추지 않고 직각으로 꺾어 6 m 를 더 걷는다(이동 전체의 직진도 0.71). 5번, 사이마다 30초 정지
    Random random = new Random(13);
    List<PositionSample> samples = new ArrayList<>();
    long t = 0;
    for (int rep = 0; rep < 5; rep++) {
      t = stopAt(samples, random, t, 0, 0, 30);
      t = path(samples, random, t, 1.0, new double[][] {{0, 0}, {6, 0}, {6, 6}});
      t = stopAt(samples, random, t, 6, 6, 30);
      t = path(samples, random, t, 1.0, new double[][] {{6, 6}, {0, 0}});
    }
    stopAt(samples, random, t, 0, 0, 60);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    // 꺾은 이동마다 직선 부분 2개 + 돌아오는 직선 1개
    assertThat(m.gaitSegments()).as("직선 부분 수").isGreaterThanOrEqualTo(10);
    assertThat(m.gaitSpeedMps()).as("보행 속도").isNotNull().isCloseTo(1.0, within(0.05));
  }

  @Test
  void outAndBackWithoutStoppingGivesTwoStraightParts() {
    // 8 m 를 갔다가 멈추지 않고 되돌아온다(이동 전체의 직진도 0). 3번이면 직선 부분 6개
    Random random = new Random(17);
    List<PositionSample> samples = new ArrayList<>();
    long t = 0;
    for (int rep = 0; rep < 3; rep++) {
      t = stopAt(samples, random, t, 0, 0, 30);
      t = path(samples, random, t, 0.8, new double[][] {{0, 0}, {8, 0}, {0, 0}});
    }
    stopAt(samples, random, t, 0, 0, 60);

    DailyMobility m = aggregator.aggregate(DEVICE, "P-0001", DAY, samples);

    assertThat(m.gaitSegments()).as("직선 부분 수").isEqualTo(6);
    assertThat(m.gaitSpeedMps()).as("보행 속도").isNotNull().isCloseTo(0.8, within(0.05));
  }

  @Test
  void fewerThanFiveStraightPartsGiveNoSpeed() {
    assertThat(straightWalks(4, 10).gaitSegments()).isEqualTo(4);
    assertThat(straightWalks(4, 10).gaitSpeedMps()).as("4개면 속도 없음").isNull();
    assertThat(straightWalks(5, 10).gaitSegments()).isEqualTo(5);
    assertThat(straightWalks(5, 10).gaitSpeedMps()).as("5개면 속도 있음").isNotNull();
  }

  @Test
  void straightsShorterThanTheClinicalWalkAreNotUsed() {
    // 임상 검사 거리(2.4 m)보다 짧은 1.5 m 걸음은 10번을 걸어도 쓰지 않는다. 4 m 걸음은 쓴다
    assertThat(straightWalks(10, 1.5).gaitSegments()).as("1.5 m 걸음").isZero();
    assertThat(straightWalks(10, 1.5).gaitSpeedMps()).isNull();
    assertThat(straightWalks(5, 4).gaitSegments()).as("4 m 걸음").isEqualTo(5);
    assertThat(straightWalks(5, 4).gaitSpeedMps()).isNotNull().isCloseTo(0.5, within(0.05));
  }

  @Test
  void straightPartNeedsTheClinicalWalkLength() {
    // 잡음 없는 0.8 m/s 직선. 걸은 길이가 2.4 m 에 못 미치면 직선 부분이 아니다
    assertThat(MobilityAggregator.straightParts(line(3, 0.8), 0, 3)).as("1.6 m").isEmpty();
    assertThat(MobilityAggregator.straightParts(line(4, 0.8), 0, 4)).as("2.4 m").hasSize(1);
    MobilityAggregator.StraightPart part =
        MobilityAggregator.straightParts(line(11, 0.8), 0, 11).getFirst();
    assertThat(part.length()).isCloseTo(8.0, within(1e-9));
    assertThat(part.straightness()).isCloseTo(1.0, within(1e-9));
    assertThat(part.speed()).isCloseTo(0.8, within(1e-9));
  }

  @Test
  void standingAtTheTurnDoesNotSlowTheStraightPart() {
    // 0.8 m/s 로 8 m 를 가서 3초 서 있다가 되돌아온다. 서 있던 시간과 되돌아온 걸음은 가는 길의 속도에 들어가지 않는다
    List<MobilityAggregator.Point> points = new ArrayList<>(line(11, 0.8));
    for (int k = 0; k < 3; k++) {
      points.add(new MobilityAggregator.Point(11 + k, 8.0, 0, true));
    }
    for (int k = 1; k <= 10; k++) {
      points.add(new MobilityAggregator.Point(13 + k, 8.0 - 0.8 * k, 0, true));
    }

    List<MobilityAggregator.StraightPart> parts =
        MobilityAggregator.straightParts(points, 0, points.size());

    assertThat(parts).hasSize(2);
    assertThat(parts.get(0).speed()).as("가는 길").isCloseTo(0.8, within(1e-9));
    assertThat(parts.get(1).speed()).as("오는 길").isCloseTo(0.8, within(1e-9));
  }

  /** x 축을 따라 일정한 속도로 걷는 잡음 없는 1 Hz 위치 {@code count} 개 */
  private static List<MobilityAggregator.Point> line(int count, double speed) {
    List<MobilityAggregator.Point> points = new ArrayList<>();
    for (int k = 0; k < count; k++) {
      points.add(new MobilityAggregator.Point(k, speed * k, 0, true));
    }
    return points;
  }

  /** 같은 길이의 직선을 0.5 m/s 로 여러 번 왕복하고 사이마다 30초 정지 */
  private DailyMobility straightWalks(int count, double lengthM) {
    Random random = new Random(19);
    List<PositionSample> samples = new ArrayList<>();
    long t = 0;
    double x = 0;
    for (int rep = 0; rep < count; rep++) {
      t = stopAt(samples, random, t, x, 0, 30);
      double to = x == 0 ? lengthM : 0;
      t = path(samples, random, t, 0.5, new double[][] {{x, 0}, {to, 0}});
      x = to;
    }
    stopAt(samples, random, t, x, 0, 60);
    // 길이 조건만 보려고 모두 valid 로 둔다(짧은 걸음은 점이 적어 degraded 한두 개로 valid 비율 조건에 걸린다)
    samples.replaceAll(p -> new PositionSample(p.measuredAt(), p.x(), p.y(), p.zoneId(), true));
    return aggregator.aggregate(DEVICE, "P-0001", DAY, samples);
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

  /** 정지(임의 좌표): 10초에 한 점(σ 잡음). 끝 시각(초)을 돌려준다 */
  private static long stopAt(
      List<PositionSample> out, Random random, long from, double x, double y, long seconds) {
    for (long t = from; t < from + seconds; t += 10) {
      out.add(
          sample(t, x + random.nextGaussian() * SIGMA, y + random.nextGaussian() * SIGMA, random));
    }
    return from + seconds;
  }

  /** 꺾은선을 멈추지 않고 일정한 속도로 걷는다: 1초에 한 점(σ 잡음). 끝 시각(초)을 돌려준다 */
  private static long path(
      List<PositionSample> out, Random random, long from, double speed, double[][] waypoints) {
    double total = 0;
    for (int i = 1; i < waypoints.length; i++) {
      total +=
          Math.hypot(waypoints[i][0] - waypoints[i - 1][0], waypoints[i][1] - waypoints[i - 1][1]);
    }
    long seconds = Math.round(total / speed);
    for (long t = from; t <= from + seconds; t++) {
      double walked = total * (t - from) / seconds;
      double x = waypoints[waypoints.length - 1][0];
      double y = waypoints[waypoints.length - 1][1];
      for (int i = 1; i < waypoints.length; i++) {
        double leg =
            Math.hypot(
                waypoints[i][0] - waypoints[i - 1][0], waypoints[i][1] - waypoints[i - 1][1]);
        if (walked <= leg) {
          x = waypoints[i - 1][0] + (waypoints[i][0] - waypoints[i - 1][0]) * walked / leg;
          y = waypoints[i - 1][1] + (waypoints[i][1] - waypoints[i - 1][1]) * walked / leg;
          break;
        }
        walked -= leg;
      }
      out.add(
          sample(t, x + random.nextGaussian() * SIGMA, y + random.nextGaussian() * SIGMA, random));
    }
    return from + seconds + 1;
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
