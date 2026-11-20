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
 *   <li>지표: 보행 속도 = 이동 구간 안에서 잘라 낸 직선 부분(길이 {@value #GAIT_MIN_LENGTH_M} m 이상·직진도 {@value
 *       #GAIT_MIN_STRAIGHTNESS} 이상·valid 비율 {@value #GAIT_MIN_VALID_RATIO} 이상) 속도의 중앙값({@value
 *       #GAIT_MIN_SEGMENTS}개 미만이면 없음). 직선 부분의 속도는 양 끝 {@value #GAIT_GATE_M} m 를 뺀 가운데 구간으로 잰다. 총 이동
 *       거리 = 이동 구간 길이 합. 연속 보행 = 이동 구간 최대 길이. 회전 반경 = 1 Hz 위치의 평균점에서 떨어진 거리의 RMS
 *   <li>품질: 위치가 하나도 없는 날만 insufficient. 위치가 있는 시간(분)은 조건이 아니다(기록만 한다)
 * </ol>
 *
 * <p>직선 부분을 잘라 쓰는 이유(2026-11-13 실측): 이동 구간 전체(멈춤~멈춤)의 직진도를 보면 한 번만 꺾어도 곧게 걸은 부분까지 버려진다. 실제 태그로 115
 * m 를 걸은 날 직선 구간이 0개였고, 같은 위치에서 직선 부분만 자르면 직진도 0.91~1.00 인 구간이 11개 나왔다. 선행 시스템(TigerPlace Kinect)도
 * 걸음에서 직진도가 떨어지는 부분만 뺀다. 곡선 보행은 직선보다 느려(8자 경로에서 약 16 %, Zancan 2021) 섞지 않는다.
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

  /** 직선 부분 최소 길이. 임상 보행 속도 검사의 거리와 맞춘다: SPPB 의 원래 검사가 8피트(2.4 m) 보행이다(Guralnik 1994) */
  public static final double GAIT_MIN_LENGTH_M = 2.4;

  public static final double GAIT_MIN_STRAIGHTNESS = 0.9;
  public static final double GAIT_MIN_VALID_RATIO = 0.8;

  /** 하루 보행 속도를 내는 최소 직선 부분 수. 문헌 값이 아닌 측정 처리 설정이다 */
  public static final int GAIT_MIN_SEGMENTS = 5;

  /** 직선 부분의 속도를 잴 때 양 끝에서 빼는 길이. 정지 반경과 같게 둔다(그 안은 멈춘 것과 구분하지 않으므로). 문헌 값이 아닌 측정 처리 설정이다 */
  public static final double GAIT_GATE_M = STOP_RADIUS_M;

  public DailyMobility aggregate(
      UUID deviceId, String emrPatientId, LocalDate day, List<PositionSample> samples) {
    Computed c = compute(samples);
    // 위치가 있는 시간은 조건이 아니다. 보행 속도는 직선 부분 속도의 중앙값이라 착용 시간에 따라 달라지지 않는다
    MobilityQuality quality = c.empty() ? MobilityQuality.INSUFFICIENT : MobilityQuality.OK;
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
      for (Span span : movingSpans(track)) {
        Segment seg = segment(track, span.from(), span.to());
        total += seg.length();
        sustained = Math.max(sustained, seg.length());
        for (StraightPart part : straightParts(track, span.from(), span.to())) {
          gaitSpeeds.add(part.speed());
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

  /** 트랙 하나의 이동 구간(점 범위). 정지 구간을 먼저 찾고 그 사이가 이동이다. 짧은 이동(지터)은 뺀다 */
  static List<Span> movingSpans(List<Point> points) {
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
    List<Span> spans = new ArrayList<>();
    int start = -1;
    for (int k = 0; k <= n; k++) {
      boolean moving = k < n && !stopped[k];
      if (moving && start < 0) {
        start = k;
      }
      if (!moving && start >= 0) {
        // 양쪽 정지 구간의 경계점을 한 점씩 넣어 정지 중심에서 걸어 나온 거리도 길이에 들어가게
        Span span = new Span(Math.max(0, start - 1), Math.min(n, k + 1));
        Segment seg = segment(points, span.from(), span.to());
        if (seg.seconds() >= MERGE_MIN_S && seg.length() >= MERGE_MIN_M) {
          spans.add(span);
        }
        start = -1;
      }
    }
    return spans;
  }

  /**
   * 이동 구간 {@code [from, to)} 안에서 곧게 걸은 부분만 잘라 낸다. 앞에서부터, 조건(길이 {@value #GAIT_MIN_LENGTH_M} m 이상·직진도
   * {@value #GAIT_MIN_STRAIGHTNESS} 이상·valid 비율 {@value #GAIT_MIN_VALID_RATIO} 이상)을 채우는 가장 긴 부분을
   * 겹치지 않게 뽑는다. 꺾이거나 되돌아온 이동도 그 안의 직선 부분은 속도 계산에 쓰인다.
   */
  static List<StraightPart> straightParts(List<Point> points, int from, int to) {
    int n = to - from;
    double[] length = new double[n]; // length[i] = 첫 점에서 i 번째 점까지 걸은 길이
    int[] valid = new int[n + 1]; // valid[i] = 앞 i 개 점 중 valid 수
    for (int i = 0; i < n; i++) {
      if (i > 0) {
        length[i] = length[i - 1] + distance(points.get(from + i - 1), points.get(from + i));
      }
      valid[i + 1] = valid[i] + (points.get(from + i).valid() ? 1 : 0);
    }
    List<StraightPart> parts = new ArrayList<>();
    int a = 0;
    while (a < n - 1) {
      int end = -1;
      for (int b = n - 1; b > a; b--) {
        double walked = length[b] - length[a];
        if (walked < GAIT_MIN_LENGTH_M) {
          break; // 끝을 더 당기면 짧아질 뿐이다
        }
        double net = distance(points.get(from + a), points.get(from + b));
        double validRatio = (double) (valid[b + 1] - valid[a]) / (b - a + 1);
        if (net / walked >= GAIT_MIN_STRAIGHTNESS && validRatio >= GAIT_MIN_VALID_RATIO) {
          parts.add(
              new StraightPart(
                  walked, net / walked, validRatio, gateSpeed(points, from + a, from + b)));
          end = b;
          break;
        }
      }
      a = end < 0 ? a + 1 : end;
    }
    return parts;
  }

  /**
   * 직선 부분 {@code first..last} 의 속도. 양 끝에서 {@value #GAIT_GATE_M} m 안쪽에 선을 하나씩 긋고, 두 선을 지난 시각의 차로
   * 잰다(선을 지난 시각은 앞뒤 1초 위치 사이를 비례로 나눈다).
   *
   * <p>끝 선은 처음 넘은 때, 시작 선은 그 전에 마지막으로 안쪽에 있던 때를 쓴다. 그래서 출발 전에 서 있던 시간, 되돌아서는 지점에서 머문 시간, 되돌아온 걸음은
   * 속도에 들어가지 않는다. 임상 보행 검사가 가속·감속 구간을 빼고 가운데 구간의 시간을 재는 것과 같은 방식이다.
   */
  static double gateSpeed(List<Point> points, int first, int last) {
    Point p0 = points.get(first);
    Point p1 = points.get(last);
    double chord = distance(p0, p1);
    double ux = (p1.x() - p0.x()) / chord;
    double uy = (p1.y() - p0.y()) / chord;
    double startLine = GAIT_GATE_M;
    double endLine = chord - GAIT_GATE_M;
    // 끝 선을 처음 넘은 점. 마지막 점의 진행 거리가 chord 라 반드시 있다
    int e = first + 1;
    while (progress(points.get(e), p0, ux, uy) < endLine) {
      e++;
    }
    // 그 전에 시작 선 안쪽에 있던 마지막 점. 첫 점의 진행 거리가 0 이라 반드시 있다
    int s = e - 1;
    while (progress(points.get(s), p0, ux, uy) > startLine) {
      s--;
    }
    double startAt = crossedAt(points, s, startLine, p0, ux, uy);
    double endAt = crossedAt(points, e - 1, endLine, p0, ux, uy);
    return (endLine - startLine) / (endAt - startAt);
  }

  /** 점 {@code i} 와 {@code i + 1} 사이에서 진행 거리가 {@code line} 이 된 시각(초) */
  private static double crossedAt(
      List<Point> points, int i, double line, Point origin, double ux, double uy) {
    Point a = points.get(i);
    Point b = points.get(i + 1);
    double pa = progress(a, origin, ux, uy);
    double pb = progress(b, origin, ux, uy);
    return a.sec() + (line - pa) / (pb - pa) * (b.sec() - a.sec());
  }

  /** 직선 부분의 시작점에서 끝점 방향으로 나아간 거리(m) */
  private static double progress(Point p, Point origin, double ux, double uy) {
    return (p.x() - origin.x()) * ux + (p.y() - origin.y()) * uy;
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
    for (int k = from + 1; k < to; k++) {
      length += distance(points.get(k - 1), points.get(k));
    }
    double seconds = Math.max(1, points.get(to - 1).sec() - points.get(from).sec());
    return new Segment(length, seconds);
  }

  private static double distance(Point a, Point b) {
    return Math.hypot(a.x() - b.x(), a.y() - b.y());
  }

  /** 1 Hz 격자 위의 위치 */
  record Point(long sec, double x, double y, boolean valid) {}

  /** 트랙 안의 점 범위 {@code [from, to)} */
  record Span(int from, int to) {}

  /** 이동 구간 하나(멈춤에서 멈춤까지) */
  record Segment(double length, double seconds) {}

  /**
   * 이동 구간 안의 직선 부분 하나.
   *
   * @param length 걸은 길이(m)
   * @param straightness 순변위 / 길이. 1 이면 직선
   * @param validRatio valid 위치의 비율
   * @param speed 양 끝 {@value #GAIT_GATE_M} m 를 뺀 가운데 구간의 속도(m/s)
   */
  record StraightPart(double length, double straightness, double validRatio, double speed) {}
}
