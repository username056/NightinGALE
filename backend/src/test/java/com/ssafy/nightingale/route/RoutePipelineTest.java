package com.ssafy.nightingale.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 시연 데이터({@link RouteDemoData})로 판정 흐름을 메모리에서 끝까지 돌려 본다: 위치 점 → 이동 자르기 → 사실 계산 → (GMS 에 줄 입력·지도
 * 그림). DB·GMS 없이 돈다.
 *
 * <p>GMS 에 줄 입력과 지도 그림은 {@code build/route-demo/} 에 남긴다(사람이 열어 보는 용도).
 */
class RoutePipelineTest {

  /** 2026-11-13 14:00 (병원 시간). 시연 데이터의 "지금" */
  static final Instant NOW = Instant.parse("2026-11-13T05:00:00Z");

  static final UUID DEVICE = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
  static final Path OUT = Path.of("build", "route-demo");

  private static final RouteProperties PROPS = defaults();
  private static final RouteFactsCalculator CALCULATOR =
      new RouteFactsCalculator(RouteDemoData.ZONE);

  private static Map<String, Trip> trips;
  private static List<Trip> ordered;

  static RouteProperties defaults() {
    return new RouteProperties(
        true,
        RouteDemoData.ZONE,
        1.0,
        14,
        3,
        true,
        Duration.ofSeconds(10),
        Duration.ofHours(24),
        Duration.ofSeconds(15),
        Duration.ofSeconds(5),
        3.0,
        4,
        true,
        3,
        true,
        5,
        3,
        20);
  }

  @BeforeAll
  static void buildTrips() {
    trips = new LinkedHashMap<>();
    RouteDemoData.materialize(NOW)
        .forEach(
            (label, points) ->
                trips.put(
                    label,
                    TripSegmenter.toTrip(
                            DEVICE,
                            "P-DEMO",
                            points,
                            PROPS.cellSizeM(),
                            RouteDemoData.ZONE,
                            LocalTime.of(22, 0),
                            LocalTime.of(6, 0))
                        .withId(UUID.randomUUID())));
    ordered = trips.values().stream().sorted(Comparator.comparing(Trip::startedAt)).toList();
  }

  private static List<Trip> historyOf(Trip trip) {
    Instant from = trip.startedAt().minus(Duration.ofDays(PROPS.historyDays()));
    return ordered.stream()
        .filter(t -> !t.startedAt().isBefore(from) && t.startedAt().isBefore(trip.startedAt()))
        .toList();
  }

  private static RouteFacts factsOf(String label) {
    Trip trip = trips.get(label);
    return CALCULATOR.compute(trip, historyOf(trip));
  }

  /** 스캐너처럼 모든 점을 한 줄로 놓고 잘라도 시연 데이터의 이동 수 그대로 나온다 */
  @Test
  void segmenterCutsTheWholeLogIntoTheSameTrips() {
    TripSegmenter segmenter =
        new TripSegmenter(PROPS.gapSplit(), PROPS.minTripLengthM(), PROPS.minTripPoints());

    List<List<TripPoint>> runs = segmenter.runs(RouteDemoData.allPoints(NOW));

    assertThat(runs).hasSize(trips.size());
    assertThat(runs).allMatch(segmenter::isTrip);
  }

  @Test
  void usualToiletTripIsRoutineSoGmsIsNotAsked() {
    RouteFacts facts = factsOf(RouteDemoData.ROUTINE_TOILET);

    assertThat(facts.daysObserved()).isGreaterThanOrEqualTo(14);
    assertThat(facts.toZone()).isEqualTo("toilet");
    assertThat(facts.newCells()).isZero();
    assertThat(facts.reversals()).isZero();
    assertThat(facts.sameOdDaysInSlot()).isGreaterThanOrEqualTo(10);
    assertThat(facts.routine()).isTrue();
  }

  @Test
  void otherRoomIsANewDestinationWithNewCells() {
    RouteFacts facts = factsOf(RouteDemoData.OTHER_ROOM);

    assertThat(facts.toZone()).isEqualTo("room-303");
    assertThat(facts.newCells()).isGreaterThan(0);
    assertThat(facts.sameOdDays()).isZero();
    assertThat(facts.usualDestinations())
        .extracting(RouteFacts.Destination::zone)
        .contains("toilet", "lounge")
        .doesNotContain("room-303");
    assertThat(facts.routine()).isFalse();
  }

  @Test
  void backAndForthCountsReversalsOnAKnownRoute() {
    RouteFacts facts = factsOf(RouteDemoData.BACK_AND_FORTH);

    assertThat(facts.toZone()).isEqualTo("toilet");
    assertThat(facts.reversals()).isGreaterThanOrEqualTo(3);
    assertThat(facts.revisits()).isGreaterThan(0);
    assertThat(facts.usualLengthM()).isNotNull();
    assertThat(facts.lengthM()).isGreaterThan(facts.usualLengthM());
    assertThat(facts.routine()).isFalse();
  }

  @Test
  void nightStairsIsANightTripToARestrictedZone() {
    RouteFacts facts = factsOf(RouteDemoData.NIGHT_STAIRS);

    assertThat(facts.slot()).isEqualTo("night");
    assertThat(facts.start()).isEqualTo("03:12");
    assertThat(facts.toZone()).isEqualTo("stairs");
    assertThat(facts.zoneSeq()).containsSubsequence("room-101", "corridor", "lounge", "stairs");
    assertThat(facts.newCells()).isGreaterThan(0);
    assertThat(facts.sameOdDays()).isZero();
    assertThat(facts.routine()).isFalse();
  }

  /** 평소 14일의 이동은 서로를 평소 기록으로 삼으면 대부분 routine 이다(처음 며칠은 기록이 모자라 learning) */
  @Test
  void mostHistoryTripsAreRoutineOnceThereIsEnoughHistory() {
    Instant lastWeek = NOW.minus(Duration.ofDays(7));
    List<Trip> recentHistory =
        ordered.stream()
            .filter(t -> t.startedAt().isAfter(lastWeek))
            .filter(t -> t.startedAt().isBefore(NOW.minus(Duration.ofHours(20))))
            .toList();

    long routine =
        recentHistory.stream().filter(t -> CALCULATOR.compute(t, historyOf(t)).routine()).count();

    assertThat(recentHistory).hasSizeGreaterThan(50);
    assertThat((double) routine / recentHistory.size()).isGreaterThan(0.9);
  }

  /** GMS 에 줄 입력(JSON)과 지도 그림을 파일로 남긴다. 그림은 PNG 로 읽히고 빨간 선(이번 이동)이 있어야 한다 */
  @Test
  void writesPromptInputAndMapForEachScenario() throws IOException {
    Files.createDirectories(OUT);
    JsonMapper json = JsonMapper.builder().build();
    GmsRouteJudge judge = new GmsRouteJudge((user, png) -> "{}", json, 1, "none");
    List<RouteJudge.ZoneInfo> zones = new ArrayList<>();
    for (var zone : RouteDemoData.layout().zones()) {
      zones.add(
          new RouteJudge.ZoneInfo(
              zone.id(),
              zone.label(),
              zone.kind(),
              zone.id().equals("staff-only") || "exit".equals(zone.kind()),
              List.of(0, 0),
              List.of(0, 0)));
    }

    for (String label :
        List.of(
            RouteDemoData.ROUTINE_TOILET,
            RouteDemoData.OTHER_ROOM,
            RouteDemoData.BACK_AND_FORTH,
            RouteDemoData.NIGHT_STAIRS)) {
      Trip trip = trips.get(label);
      List<Trip> history = historyOf(trip);
      RouteFacts facts = CALCULATOR.compute(trip, history);
      byte[] png =
          RouteMapRenderer.render(
              RouteDemoData.layout(), RouteJudgmentService.pastPaths(history), trip.path());
      RouteJudge.Input input =
          new RouteJudge.Input(
              trip,
              facts,
              RouteJudgmentService.homeZone(history),
              CALCULATOR.similar(trip, history, PROPS.similarTrips()).stream()
                  .map(
                      past ->
                          new RouteJudge.PastTrip(
                              "",
                              "",
                              past.timeSlot().code(),
                              past.toZone(),
                              past.lengthM(),
                              past.cells()))
                  .toList(),
              zones,
              List.of(),
              png);

      Files.write(OUT.resolve(label + ".png"), png);
      Files.writeString(
          OUT.resolve(label + ".json"), judge.userMessage(input, true), StandardCharsets.UTF_8);

      var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
      assertThat(image).as(label).isNotNull();
      assertThat(image.getWidth()).isGreaterThan(600);
      assertThat(hasRed(image)).as("이번 이동(빨간 선) " + label).isTrue();
      assertThat(RouteJudgmentService.homeZone(history)).isEqualTo("room-101");
    }
  }

  private static boolean hasRed(java.awt.image.BufferedImage image) {
    for (int y = 0; y < image.getHeight(); y += 2) {
      for (int x = 0; x < image.getWidth(); x += 2) {
        int rgb = image.getRGB(x, y);
        int r = rgb >> 16 & 0xff;
        int g = rgb >> 8 & 0xff;
        int b = rgb & 0xff;
        if (r > 190 && g < 80 && b < 80) {
          return true;
        }
      }
    }
    return false;
  }
}
