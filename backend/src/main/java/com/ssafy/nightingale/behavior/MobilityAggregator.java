package com.ssafy.nightingale.behavior;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 하루치 위치({@code position_log})에서 이동 지표를 계산한다(설계 4.1~4.3). 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <ol>
 *   <li>전처리: 시각 정렬 → 공백 {@value #GAP_SPLIT_S}초 초과에서 끊어 트랙으로 나눔 → 1 Hz 리샘플(가장 가까운 값) → 이동 중앙값 평활(창
 *       {@value #SMOOTH_WINDOW}초)
 *   <li>정지/이동: {@value #STOP_MIN_S}초 이상 모든 점이 평균점 반경 {@value #STOP_RADIUS_M} m 안이면 정지. 나머지가 이동. 이동이
 *       {@value #MERGE_MIN_S}초 미만이거나 {@value #MERGE_MIN_M} m 미만이면 정지(지터)로 본다
 *   <li>지표: 보행 속도 = 길이 {@value #GAIT_MIN_LENGTH_M} m 이상·직진도 {@value #GAIT_MIN_STRAIGHTNESS}
 *       이상·valid 비율 {@value #GAIT_MIN_VALID_RATIO} 이상인 이동 구간 속도의 중앙값({@value #GAIT_MIN_SEGMENTS}개
 *       미만이면 없음). 총 이동 거리 = 이동 구간 길이 합. 연속 보행 = 이동 구간 최대 길이. 회전 반경 = 1 Hz 위치의 평균점에서 떨어진 거리의 RMS
 *   <li>품질: 위치가 있는 분 수가 {@value #MIN_VALID_MINUTES}분 미만이면 insufficient
 * </ol>
 */
public final class MobilityAggregator {

  /** 이 초과로 위치가 비면 트랙을 끊는다(측정 공백을 이동으로 세지 않게) */
  public static final long GAP_SPLIT_S = 10;

  /** 이동 중앙값 평활 창(초). 파이썬 쪽 칼만이 있어도 한 번 더, 가벼움 */
  public static final int SMOOTH_WINDOW = 5;

  public static final double STOP_RADIUS_M = 0.5;
  public static final int STOP_MIN_S = 5;
  public static final double MERGE_MIN_S = 2;
  public static final double MERGE_MIN_M = 1.0;

  /** 직선 구간 최소 길이. 임상 보행 속도 검사(SPPB 4 m 보행, Guralnik 1994·Studenski 2011)의 거리와 맞춘다 */
  public static final double GAIT_MIN_LENGTH_M = 4.0;

  public static final double GAIT_MIN_STRAIGHTNESS = 0.9;
  public static final double GAIT_MIN_VALID_RATIO = 0.8;
  public static final int GAIT_MIN_SEGMENTS = 10;

  /** 하루에 위치가 있는 분 수가 이보다 적으면 그날은 기준선·판정에서 뺀다(측정 누락을 활동 감소로 읽지 않게) */
  public static final int MIN_VALID_MINUTES = 240;

  public DailyMobility aggregate(
      UUID deviceId, String emrPatientId, LocalDate day, List<PositionSample> samples) {
    Computed c = compute(samples);
    MobilityQuality quality =
        c.validMin() >= MIN_VALID_MINUTES ? MobilityQuality.OK : MobilityQuality.INSUFFICIENT;
    if (c.empty()) {
      return new DailyMobility(
          deviceId,
          emrPatientId,
          day,
          null,
          null,
          0,
          null,
          null,
          null,
          c.zones(),
          c.validMin(),
          quality);
    }
    Double gaitSpeed = null;
    Double gaitCv = null;
    if (c.gaitSpeeds().size() >= GAIT_MIN_SEGMENTS) {
      gaitSpeed = Stats.median(c.gaitSpeeds());
      gaitCv = cv(c.gaitSpeeds());
    }
    return new DailyMobility(
        deviceId,
        emrPatientId,
        day,
        gaitSpeed,
        gaitCv,
        c.gaitSpeeds().size(),
        c.sustained(),
        c.total(),
        c.radius(),
        c.zones(),
        c.validMin(),
        quality);
  }

  /** 공통 계산 */
  private static Computed compute(List<PositionSample> samples) {
    List<PositionSample> sorted =
        samples.stream().sorted(Comparator.comparing(PositionSample::measuredAt)).toList();
    int validMin =
        (int) sorted.stream().map(s -> s.measuredAt().getEpochSecond() / 60).distinct().count();
    int validSec =
        (int) sorted.stream().map(s -> s.measuredAt().getEpochSecond()).distinct().count();
    int zones =
        (int)
            sorted.stream().map(PositionSample::zoneId).filter(Objects::nonNull).distinct().count();
    if (sorted.isEmpty()) {
      return new Computed(true, List.of(), 0, 0, 0, zones, validMin, validSec);
    }

    List<List<Point>> tracks = tracks(sorted);
    double sumX = 0;
    double sumY = 0;
    long n = 0;
    for (List<Point> track : tracks) {
      for (Point p : track) {
        sumX += p.x();
        sumY += p.y();
        n++;
      }
    }
    double meanX = sumX / n;
    double meanY = sumY / n;
    double sumSq = 0;
    for (List<Point> track : tracks) {
      for (Point p : track) {
        sumSq += (p.x() - meanX) * (p.x() - meanX) + (p.y() - meanY) * (p.y() - meanY);
      }
    }
    double radius = Math.sqrt(sumSq / n);

    List<Double> gaitSpeeds = new ArrayList<>();
    double total = 0;
    double sustained = 0;
    for (List<Point> track : tracks) {
      for (Segment seg : movingSegments(track)) {
        total += seg.length();
        sustained = Math.max(sustained, seg.length());
        if (seg.length() >= GAIT_MIN_LENGTH_M
            && seg.straightness() >= GAIT_MIN_STRAIGHTNESS
            && seg.validRatio() >= GAIT_MIN_VALID_RATIO) {
          gaitSpeeds.add(seg.speed());
        }
      }
    }
    return new Computed(false, gaitSpeeds, total, sustained, radius, zones, validMin, validSec);
  }

  /** 직선 구간 속도의 변동계수(SD / 평균) */
  private static Double cv(List<Double> speeds) {
    double mean = Stats.mean(speeds);
    return mean == 0 ? null : Stats.sd(speeds) / mean;
  }

  /** 공통 계산 결과 */
  private record Computed(
      boolean empty,
      List<Double> gaitSpeeds,
      double total,
      double sustained,
      double radius,
      int zones,
      int validMin,
      int validSec) {}

  /** 공백으로 끊은 트랙마다 1 Hz 리샘플·평활까지 */
  static List<List<Point>> tracks(List<PositionSample> sorted) {
    List<List<Point>> out = new ArrayList<>();
    int start = 0;
    for (int i = 1; i <= sorted.size(); i++) {
      boolean split =
          i == sorted.size()
              || sorted.get(i).measuredAt().getEpochSecond()
                      - sorted.get(i - 1).measuredAt().getEpochSecond()
                  > GAP_SPLIT_S;
      if (split) {
        out.add(smooth(resample(sorted.subList(start, i))));
        start = i;
      }
    }
    return out;
  }

  /** 1초 격자마다 측정 시각이 가장 가까운 값 */
  static List<Point> resample(List<PositionSample> part) {
    long t0 = part.getFirst().measuredAt().getEpochSecond();
    long t1 = part.getLast().measuredAt().getEpochSecond();
    List<Point> points = new ArrayList<>((int) (t1 - t0 + 1));
    int j = 0;
    for (long t = t0; t <= t1; t++) {
      while (j + 1 < part.size()
          && Math.abs(part.get(j + 1).measuredAt().getEpochSecond() - t)
              <= Math.abs(part.get(j).measuredAt().getEpochSecond() - t)) {
        j++;
      }
      PositionSample s = part.get(j);
      points.add(new Point(t, s.x(), s.y(), s.valid()));
    }
    return points;
  }

  /** x·y 각각 이동 중앙값(창 {@value #SMOOTH_WINDOW}, 양 끝은 있는 만큼) */
  static List<Point> smooth(List<Point> points) {
    int n = points.size();
    if (n < 3) {
      return points;
    }
    int half = SMOOTH_WINDOW / 2;
    List<Point> out = new ArrayList<>(n);
    double[] wx = new double[SMOOTH_WINDOW];
    double[] wy = new double[SMOOTH_WINDOW];
    for (int i = 0; i < n; i++) {
      int a = Math.max(0, i - half);
      int b = Math.min(n - 1, i + half);
      int k = 0;
      for (int m = a; m <= b; m++, k++) {
        wx[k] = points.get(m).x();
        wy[k] = points.get(m).y();
      }
      Point p = points.get(i);
      out.add(new Point(p.sec(), Stats.median(wx, k), Stats.median(wy, k), p.valid()));
    }
    return out;
  }

  /** 트랙 하나의 이동 구간. 정지 구간을 먼저 찾고 그 사이가 이동이다. 짧은 이동(지터)은 뺀다 */
  static List<Segment> movingSegments(List<Point> points) {
    int n = points.size();
    boolean[] stopped = new boolean[n];
    int i = 0;
    while (i < n) {
      int j = extendStop(points, i);
      if (j - i >= STOP_MIN_S) {
        Arrays.fill(stopped, i, j, true);
        i = j;
      } else {
        i++;
      }
    }
    List<Segment> segments = new ArrayList<>();
    int start = -1;
    for (int k = 0; k <= n; k++) {
      boolean moving = k < n && !stopped[k];
      if (moving && start < 0) {
        start = k;
      }
      if (!moving && start >= 0) {
        // 양쪽 정지 구간의 경계점을 한 점씩 넣어 정지 중심에서 걸어 나온 거리도 길이에 들어가게
        Segment seg = segment(points, Math.max(0, start - 1), Math.min(n, k + 1));
        if (seg.seconds() >= MERGE_MIN_S && seg.length() >= MERGE_MIN_M) {
          segments.add(seg);
        }
        start = -1;
      }
    }
    return segments;
  }

  /** {@code i} 에서 시작해 평균점 반경 {@value #STOP_RADIUS_M} m 안에 머무는 동안 늘린다. 끝(exclusive)을 돌려준다 */
  static int extendStop(List<Point> points, int i) {
    double sumX = points.get(i).x();
    double sumY = points.get(i).y();
    int count = 1;
    int j = i + 1;
    while (j < points.size()) {
      Point p = points.get(j);
      if (Math.hypot(p.x() - sumX / count, p.y() - sumY / count) > STOP_RADIUS_M) {
        break;
      }
      sumX += p.x();
      sumY += p.y();
      count++;
      j++;
    }
    return j;
  }

  static Segment segment(List<Point> points, int from, int to) {
    double length = 0;
    int valid = 0;
    for (int k = from; k < to; k++) {
      if (points.get(k).valid()) {
        valid++;
      }
      if (k > from) {
        length += distance(points.get(k - 1), points.get(k));
      }
    }
    double net = distance(points.get(from), points.get(to - 1));
    double seconds = Math.max(1, points.get(to - 1).sec() - points.get(from).sec());
    return new Segment(length, net, seconds, (double) valid / (to - from));
  }

  private static double distance(Point a, Point b) {
    return Math.hypot(a.x() - b.x(), a.y() - b.y());
  }

  /** 1 Hz 격자 위의 위치 */
  record Point(long sec, double x, double y, boolean valid) {}

  /** 이동 구간 하나 */
  record Segment(double length, double net, double seconds, double validRatio) {
    double speed() {
      return length / seconds;
    }

    /** 순변위 / 길이. 1 이면 직선 */
    double straightness() {
      return length == 0 ? 0 : net / length;
    }
  }
}
