package com.ssafy.nightingale.route;

import com.ssafy.nightingale.route.RouteCells.Cell;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 이동 한 번을 평소 기록(직전 14일의 이동)과 비교해 {@link RouteFacts} 를 만든다. 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <p>여기 상수들은 측정 처리 설정이다. "평소와 다른가"의 기준이 아니라 GMS 에 줄 사실을 세는 방법이다.
 */
public final class RouteFactsCalculator {

  /** 출발·도착 지점이 이 칸 수 안이면 같은 지점으로 본다(UWB 흔들림·멈춘 자리 차이) */
  static final int NEAR_CELLS = 2;

  /** 되돌아섬을 셀 때 이만큼 벗어나야 다음 지점으로 넘어간다. 제자리 흔들림을 방향 전환으로 세지 않게 */
  static final double WAYPOINT_M = 1.0;

  /** 이 값보다 작으면(150도 넘게 꺾이면) 되돌아선 것 */
  static final double REVERSAL_COS = Math.cos(Math.toRadians(150));

  /**
   * 칸을 떠났다가 다시 들어오면 "다시 들어옴"(칸 순서에서 이만큼 떨어져 다시 나옴). 칸 순서는 경계 흔들림을 이미 걸렀으므로({@link
   * RouteCells#STICKY_M}) 다른 칸 하나만 거쳐 돌아와도 센다
   */
  static final int REVISIT_GAP = 2;

  static final int MAX_DESTINATIONS = 5;
  static final int MAX_NEW_CELLS_LISTED = 20;

  private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

  private final ZoneId zone;

  public RouteFactsCalculator(ZoneId zone) {
    this.zone = zone;
  }

  /**
   * @param trip 판정할 이동
   * @param history 그 태그의 평소 이동(이 이동보다 앞선 것만)
   */
  public RouteFacts compute(Trip trip, List<Trip> history) {
    List<Cell> cells = RouteCells.parse(trip.cells());
    Set<LocalDate> days = new HashSet<>();
    Set<Cell> visited = new HashSet<>();
    List<Trip> sameOrigin = new ArrayList<>();
    for (Trip past : history) {
      days.add(dayOf(past));
      List<Cell> pastCells = RouteCells.parse(past.cells());
      visited.addAll(RouteCells.dilate(pastCells));
      if (near(first(cells), first(pastCells))) {
        sameOrigin.add(past);
      }
    }

    Map<String, int[]> destinationTrips = new LinkedHashMap<>();
    Map<String, Set<LocalDate>> destinationDays = new HashMap<>();
    int sameOdTrips = 0;
    Set<LocalDate> sameOdDays = new HashSet<>();
    Set<LocalDate> sameOdDaysInSlot = new HashSet<>();
    List<Double> sameOdLengths = new ArrayList<>();
    for (Trip past : sameOrigin) {
      String zoneId = past.toZone() == null ? "unknown" : past.toZone();
      destinationTrips.computeIfAbsent(zoneId, k -> new int[1])[0]++;
      destinationDays.computeIfAbsent(zoneId, k -> new HashSet<>()).add(dayOf(past));
      if (near(last(cells), last(RouteCells.parse(past.cells())))) {
        sameOdTrips++;
        sameOdDays.add(dayOf(past));
        sameOdLengths.add(past.lengthM());
        if (past.timeSlot() == trip.timeSlot()) {
          sameOdDaysInSlot.add(dayOf(past));
        }
      }
    }
    List<RouteFacts.Destination> destinations =
        destinationTrips.entrySet().stream()
            .map(
                e ->
                    new RouteFacts.Destination(
                        e.getKey(), e.getValue()[0], destinationDays.get(e.getKey()).size()))
            .sorted(Comparator.comparingInt(RouteFacts.Destination::trips).reversed())
            .limit(MAX_DESTINATIONS)
            .toList();

    List<String> newCells =
        cells.stream().distinct().filter(c -> !visited.contains(c)).map(Cell::label).toList();

    return new RouteFacts(
        localTime(trip).format(HHMM),
        trip.timeSlot().code(),
        trip.lengthM(),
        trip.durationS(),
        trip.fromZone(),
        trip.toZone(),
        trip.zoneSeq(),
        days.size(),
        history.size(),
        sameOrigin.size(),
        destinations,
        sameOdTrips,
        sameOdDays.size(),
        sameOdDaysInSlot.size(),
        median(sameOdLengths),
        newCells.size(),
        newCells.stream().limit(MAX_NEW_CELLS_LISTED).toList(),
        reversals(trip.path()),
        revisits(trip.cells()));
  }

  /**
   * GMS 에 같이 줄 비슷한 과거 이동. 출발 지점이 같은 것 중 도착 구역이 같은 것을 먼저, 그다음 출발 시각(하루 중 시각)이 가까운 순.
   *
   * @return 최대 {@code limit} 개
   */
  public List<Trip> similar(Trip trip, List<Trip> history, int limit) {
    List<Cell> cells = RouteCells.parse(trip.cells());
    int minute = minuteOfDay(trip);
    return history.stream()
        .filter(past -> near(first(cells), first(RouteCells.parse(past.cells()))))
        .sorted(
            Comparator.comparing(
                    (Trip past) -> !java.util.Objects.equals(past.toZone(), trip.toZone()))
                .thenComparingInt(past -> clockDistance(minute, minuteOfDay(past))))
        .limit(limit)
        .toList();
  }

  /**
   * 되돌아선 횟수. 직전 지점에서 {@value #WAYPOINT_M} m 이상 벗어날 때마다 지점을 하나 찍고, 이어진 두 구간이 150도 넘게 꺾이면 센다. 지점 간격을
   * 두는 것은 제자리 흔들림을 방향 전환으로 세지 않기 위해서다.
   */
  static int reversals(List<List<Double>> path) {
    List<double[]> waypoints = new ArrayList<>();
    for (List<Double> p : path) {
      double x = p.get(0);
      double y = p.get(1);
      if (waypoints.isEmpty()) {
        waypoints.add(new double[] {x, y});
        continue;
      }
      double[] lastWaypoint = waypoints.get(waypoints.size() - 1);
      if (Math.hypot(x - lastWaypoint[0], y - lastWaypoint[1]) >= WAYPOINT_M) {
        waypoints.add(new double[] {x, y});
      }
    }
    int count = 0;
    for (int i = 2; i < waypoints.size(); i++) {
      double ax = waypoints.get(i - 1)[0] - waypoints.get(i - 2)[0];
      double ay = waypoints.get(i - 1)[1] - waypoints.get(i - 2)[1];
      double bx = waypoints.get(i)[0] - waypoints.get(i - 1)[0];
      double by = waypoints.get(i)[1] - waypoints.get(i - 1)[1];
      double cos = (ax * bx + ay * by) / (Math.hypot(ax, ay) * Math.hypot(bx, by));
      if (cos < REVERSAL_COS) {
        count++;
      }
    }
    return count;
  }

  /** 지나간 칸을 떠났다가 다시 들어온 횟수 */
  static int revisits(List<String> cells) {
    Map<String, Integer> lastSeen = new HashMap<>();
    int count = 0;
    for (int i = 0; i < cells.size(); i++) {
      Integer before = lastSeen.put(cells.get(i), i);
      if (before != null && i - before >= REVISIT_GAP) {
        count++;
      }
    }
    return count;
  }

  private static boolean near(Cell a, Cell b) {
    return a != null && b != null && a.distanceTo(b) <= NEAR_CELLS;
  }

  private static Cell first(List<Cell> cells) {
    return cells.isEmpty() ? null : cells.get(0);
  }

  private static Cell last(List<Cell> cells) {
    return cells.isEmpty() ? null : cells.get(cells.size() - 1);
  }

  private static Double median(List<Double> values) {
    if (values.isEmpty()) {
      return null;
    }
    List<Double> sorted = values.stream().sorted().toList();
    int n = sorted.size();
    double median =
        n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    return Math.round(median * 10) / 10.0;
  }

  LocalDate dayOf(Trip trip) {
    return trip.startedAt().atZone(zone).toLocalDate();
  }

  LocalTime localTime(Trip trip) {
    return trip.startedAt().atZone(zone).toLocalTime();
  }

  private int minuteOfDay(Trip trip) {
    LocalTime t = localTime(trip);
    return t.getHour() * 60 + t.getMinute();
  }

  /** 하루 중 시각 차이(분). 23:50 과 00:10 은 20분 */
  private static int clockDistance(int a, int b) {
    int d = Math.abs(a - b);
    return Math.min(d, 24 * 60 - d);
  }
}
