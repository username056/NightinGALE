package com.ssafy.nightingale.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 위치 이력을 이동으로 자르는 규칙과 칸·사실 계산의 작은 부분들. */
class TripSegmenterTest {

  private static final Instant T0 = Instant.parse("2026-11-13T01:00:00Z"); // 병원 시간 10:00
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private final TripSegmenter segmenter = new TripSegmenter(Duration.ofSeconds(5), 3.0, 4);

  private static TripPoint at(long second, double x, double y) {
    return new TripPoint(T0.plusSeconds(second), x, y, "room-101", false);
  }

  /** 멈춰 있을 때는 10초에 한 점, 걸을 때는 1초에 한 점. 5초 넘는 간격에서 끊는다 */
  @Test
  void splitsWhereTheLogGoesQuiet() {
    List<TripPoint> points = new ArrayList<>();
    points.add(at(0, 9.5, 3.0));
    points.add(at(10, 9.5, 3.0));
    for (int i = 0; i <= 8; i++) { // 12~20초: 0.8 m/s 로 6.4 m
      points.add(at(12 + i, 9.5 + 0.8 * i, 3.0));
    }
    points.add(at(30, 15.9, 3.0));
    points.add(at(40, 15.9, 3.0));

    List<List<TripPoint>> runs = segmenter.runs(points);

    assertThat(runs).hasSize(4);
    assertThat(runs.get(1)).hasSize(10); // 10초의 멈춘 점이 출발점으로 붙는다
    assertThat(segmenter.isTrip(runs.get(0))).isFalse();
    assertThat(segmenter.isTrip(runs.get(1))).isTrue();
    assertThat(TripSegmenter.length(runs.get(1)))
        .isCloseTo(6.4, org.assertj.core.data.Offset.offset(1e-9));
  }

  /** 제자리에서 좌표가 흔들려 점이 이어져도, 출발점에서 1.5 m 를 벗어나지 않으면 이동이 아니다 */
  @Test
  void jitterInPlaceIsNotATrip() {
    List<TripPoint> jitter = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      jitter.add(at(i, 9.5 + (i % 2 == 0 ? 0.35 : -0.35), 3.0));
    }

    assertThat(TripSegmenter.length(jitter)).isGreaterThan(3.0);
    assertThat(segmenter.isTrip(jitter)).isFalse();
  }

  @Test
  void buildsATripWithZonesCellsAndTimeSlot() {
    List<TripPoint> run =
        List.of(
            new TripPoint(T0, 13.4, 7.6, "room-101", false),
            new TripPoint(T0.plusSeconds(1), 13.6, 8.4, "corridor", true),
            new TripPoint(T0.plusSeconds(2), 14.4, 9.3, "corridor", false),
            new TripPoint(T0.plusSeconds(3), 15.3, 9.3, "corridor", false));

    Trip trip =
        TripSegmenter.toTrip(
            UUID.randomUUID(), "P-1", run, 1.0, SEOUL, LocalTime.of(22, 0), LocalTime.of(6, 0));

    assertThat(trip.timeSlot()).isEqualTo(TimeSlot.DAY);
    assertThat(trip.fromZone()).isEqualTo("room-101");
    assertThat(trip.toZone()).isEqualTo("corridor");
    assertThat(trip.zoneSeq()).containsExactly("room-101", "corridor");
    assertThat(trip.cells()).containsExactly("13,7", "13,8", "14,9", "15,9");
    assertThat(trip.path()).hasSize(4);
    assertThat(trip.replay()).isTrue();
    assertThat(trip.durationS()).isEqualTo(3);
  }

  @Test
  void nightWindowCrossesMidnight() {
    LocalTime start = LocalTime.of(22, 0);
    LocalTime end = LocalTime.of(6, 0);

    assertThat(TimeSlot.at(LocalTime.of(23, 30), start, end)).isEqualTo(TimeSlot.NIGHT);
    assertThat(TimeSlot.at(LocalTime.of(3, 12), start, end)).isEqualTo(TimeSlot.NIGHT);
    assertThat(TimeSlot.at(LocalTime.of(6, 0), start, end)).isEqualTo(TimeSlot.DAY);
    assertThat(TimeSlot.at(LocalTime.of(21, 59), start, end)).isEqualTo(TimeSlot.DAY);
    assertThat(TimeSlot.at(LocalTime.of(13, 0), LocalTime.of(12, 0), LocalTime.of(14, 0)))
        .isEqualTo(TimeSlot.NIGHT);
  }

  /** 칸 경계에서 좌표가 흔들려도 0.2 m 넘게 벗어나기 전에는 칸을 바꾸지 않는다. 실제로 되돌아간 것은 남는다 */
  @Test
  void cellSequenceIgnoresBoundaryFlickerButKeepsRealReturns() {
    List<TripPoint> points =
        List.of(
            at(0, 9.9, 3.5),
            at(1, 10.1, 3.5),
            at(2, 9.95, 3.5),
            at(3, 10.5, 3.5),
            at(4, 11.5, 3.5),
            at(5, 10.5, 3.5),
            at(6, 9.5, 3.5),
            at(7, -0.5, -0.5));

    assertThat(RouteCells.sequence(points, 1.0))
        .containsExactly("9,3", "10,3", "11,3", "10,3", "9,3", "-1,-1");
    assertThat(RouteCells.Cell.parse("-1,-1")).isEqualTo(new RouteCells.Cell(-1, -1));
    assertThat(new RouteCells.Cell(3, 4).distanceTo(new RouteCells.Cell(5, 3))).isEqualTo(2);
  }

  @Test
  void reversalsIgnoreSmallWobbleButCountTurningBack() {
    List<List<Double>> straight = new ArrayList<>();
    for (int i = 0; i <= 20; i++) {
      straight.add(List.of(i * 0.5, 9.3 + (i % 2 == 0 ? 0.1 : -0.1)));
    }
    List<List<Double>> backAndForth = new ArrayList<>(straight);
    for (int i = 20; i >= 8; i--) {
      backAndForth.add(List.of(i * 0.5, 9.3));
    }
    for (int i = 8; i <= 24; i++) {
      backAndForth.add(List.of(i * 0.5, 9.3));
    }

    assertThat(RouteFactsCalculator.reversals(straight)).isZero();
    assertThat(RouteFactsCalculator.reversals(backAndForth)).isEqualTo(2);
  }

  @Test
  void revisitsCountComingBackAfterLeaving() {
    assertThat(RouteFactsCalculator.revisits(List.of("1,1", "2,1", "3,1", "4,1"))).isZero();
    assertThat(
            RouteFactsCalculator.revisits(
                List.of("1,1", "2,1", "3,1", "4,1", "3,1", "2,1", "3,1", "4,1", "5,1")))
        .isEqualTo(4);
  }
}
