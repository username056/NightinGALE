package com.ssafy.nightingale.route;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 위치 이력을 이동 한 번씩으로 자른다. 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <p>위치 이력({@code behavior.PositionLogWriter})은 0.3 m 이상 움직였으면 1초에 1개, 아니면 10초에 1개를 남긴다. 그래서 점 사이
 * 간격이 {@code gapSplit}(기본 5초)보다 길면 그 사이는 멈춰 있던 것이고, 간격이 짧게 이어진 묶음이 이동 한 번이다. 제자리에서 좌표가 흔들려 생긴 짧은
 * 묶음은 길이·점 수·출발점에서 벗어난 거리로 거른다.
 *
 * <p>여기 값들은 측정 처리 설정이다(판정 기준 아님).
 */
public final class TripSegmenter {

  /** 출발점에서 이만큼은 벗어나야 이동으로 본다. 제자리 흔들림이 길이만 쌓인 묶음을 거른다 */
  static final double MIN_REACH_M = 1.5;

  private final Duration gapSplit;
  private final double minLengthM;
  private final int minPoints;

  public TripSegmenter(Duration gapSplit, double minLengthM, int minPoints) {
    this.gapSplit = gapSplit;
    this.minLengthM = minLengthM;
    this.minPoints = minPoints;
  }

  /**
   * 시각 순으로 정렬된 점들을 간격으로 끊은 묶음들. 이동인지는 {@link #isTrip} 으로 따로 본다.
   *
   * @return 묶음 목록(시각 순). 점이 없으면 빈 목록
   */
  public List<List<TripPoint>> runs(List<TripPoint> points) {
    List<List<TripPoint>> runs = new ArrayList<>();
    List<TripPoint> current = new ArrayList<>();
    for (TripPoint p : points) {
      if (!current.isEmpty()) {
        Duration gap = Duration.between(current.get(current.size() - 1).at(), p.at());
        if (gap.isNegative() || gap.compareTo(gapSplit) > 0) {
          runs.add(current);
          current = new ArrayList<>();
        }
      }
      current.add(p);
    }
    if (!current.isEmpty()) {
      runs.add(current);
    }
    return runs;
  }

  /** 묶음이 이동인지: 점 수·길이·출발점에서 벗어난 거리 */
  public boolean isTrip(List<TripPoint> run) {
    if (run.size() < minPoints || length(run) < minLengthM) {
      return false;
    }
    TripPoint start = run.get(0);
    for (TripPoint p : run) {
      if (Math.hypot(p.x() - start.x(), p.y() - start.y()) >= MIN_REACH_M) {
        return true;
      }
    }
    return false;
  }

  /** 점 사이 거리 합(m) */
  public static double length(List<TripPoint> points) {
    double sum = 0;
    for (int i = 1; i < points.size(); i++) {
      sum +=
          Math.hypot(
              points.get(i).x() - points.get(i - 1).x(), points.get(i).y() - points.get(i - 1).y());
    }
    return sum;
  }

  /**
   * 묶음 → 이동(저장 전, id 없음).
   *
   * @param zone 주간·야간을 나눌 시간대
   * @param nightStart 야간 시작
   * @param nightEnd 야간 끝
   */
  public static Trip toTrip(
      UUID deviceId,
      String emrPatientId,
      List<TripPoint> run,
      double cellSizeM,
      ZoneId zone,
      LocalTime nightStart,
      LocalTime nightEnd) {
    TripPoint first = run.get(0);
    TripPoint last = run.get(run.size() - 1);
    List<String> zoneSeq = new ArrayList<>();
    List<List<Double>> path = new ArrayList<>(run.size());
    boolean replay = false;
    for (TripPoint p : run) {
      if (p.zoneId() != null
          && (zoneSeq.isEmpty() || !zoneSeq.get(zoneSeq.size() - 1).equals(p.zoneId()))) {
        zoneSeq.add(p.zoneId());
      }
      path.add(List.of(round1(p.x()), round1(p.y())));
      replay |= p.replay();
    }
    return new Trip(
        null,
        deviceId,
        emrPatientId,
        first.at(),
        last.at(),
        TimeSlot.at(localTime(first.at(), zone), nightStart, nightEnd),
        first.zoneId(),
        last.zoneId(),
        List.copyOf(zoneSeq),
        Math.round(length(run) * 10) / 10.0,
        RouteCells.sequence(run, cellSizeM),
        List.copyOf(path),
        replay);
  }

  static LocalTime localTime(Instant at, ZoneId zone) {
    return at.atZone(zone).toLocalTime();
  }

  private static double round1(double v) {
    return Math.round(v * 10) / 10.0;
  }
}
