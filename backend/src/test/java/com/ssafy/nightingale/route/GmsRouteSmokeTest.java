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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 GMS 로 경로 판정을 불러 보는 수동 스모크 테스트. CI·평소 빌드에서는 건너뛴다.
 *
 * <ul>
 *   <li>실행: 환경 변수 GMS_SMOKE=true. GMS 키·주소·모델은 backend/.env 에서 읽는다(같은 이름 환경 변수가 있으면 그쪽 우선). 키는
 *       OPENAI_API_KEY, 주소는 OPENAI_BASE_URL(기본 GMS), 모델은 LLM_MODEL(기본 gpt-6-luna)
 *   <li>DB·Docker 가 필요 없다. Spring 컨텍스트를 띄우지 않고 GMS 클라이언트만 직접 만든다(차팅의 {@code GmsFdarSmokeTest} 는
 *       컨텍스트를 띄워 Docker 가 필요하다)
 *   <li>입력: 시연 데이터({@link RouteDemoData})의 오늘 이동 네 가지(평소대로 화장실, 옆 병실, 복도에서 왔다 갔다, 밤에 비상계단)
 *   <li>결과: build/gms-smoke/route/{이름}.json (보낸 사실·판정·그림을 받았는지·소요 시간)과 같은 이름의 지도 그림
 *   <li>통과 판정은 GMS 가 형식에 맞게 답했는지만 본다. 판정 내용은 사람이 기대와 비교한다. 모델 출력은 매번 달라질 수 있다
 *   <li>가상 데이터다. 실제 환자 데이터를 쓰지 않는다. 키는 출력하지 않는다
 * </ul>
 */
@EnabledIfEnvironmentVariable(named = "GMS_SMOKE", matches = "true")
class GmsRouteSmokeTest {

  private static final String DEFAULT_BASE_URL = "https://gms.ssafy.io/gmsapi/api.openai.com/v1";
  private static final String DEFAULT_MODEL = "gpt-6-luna";

  private static final Instant NOW = Instant.parse("2026-11-13T05:00:00Z");
  private static final Path OUT = Path.of("build", "gms-smoke", "route");

  @Test
  void judgesTheDemoScenarios() throws IOException {
    Map<String, String> dotEnv = readDotEnv(Path.of(".env"));
    String apiKey = setting("OPENAI_API_KEY", dotEnv, null);
    assertThat(apiKey).as("backend/.env 또는 환경 변수에 OPENAI_API_KEY 필요").isNotBlank();
    String model = setting("LLM_MODEL", dotEnv, DEFAULT_MODEL);
    OpenAiChatModel chatModel =
        OpenAiChatModel.builder()
            .options(
                OpenAiChatOptions.builder()
                    .apiKey(apiKey)
                    .baseUrl(setting("OPENAI_BASE_URL", dotEnv, DEFAULT_BASE_URL))
                    .model(model)
                    .timeout(Duration.ofSeconds(60))
                    .maxRetries(0)
                    .build())
            .build();
    JsonMapper json = JsonMapper.builder().build();
    GmsRouteJudge judge =
        new GmsRouteJudge(ChatClient.builder(chatModel), json, RoutePipelineTest.defaults(), model);

    Files.createDirectories(OUT);
    RouteFactsCalculator calculator = new RouteFactsCalculator(RouteDemoData.ZONE);
    Map<String, Trip> trips = new LinkedHashMap<>();
    RouteDemoData.materialize(NOW)
        .forEach(
            (label, points) ->
                trips.put(
                    label,
                    TripSegmenter.toTrip(
                            UUID.randomUUID(),
                            null,
                            points,
                            1.0,
                            RouteDemoData.ZONE,
                            LocalTime.of(22, 0),
                            LocalTime.of(6, 0))
                        .withId(UUID.randomUUID())));
    List<Trip> ordered =
        trips.values().stream().sorted(Comparator.comparing(Trip::startedAt)).toList();
    List<RouteJudge.ZoneInfo> zones = new ArrayList<>();
    for (var zone : RouteDemoData.layout().zones()) {
      double minX = zone.polygon().stream().mapToDouble(p -> p.get(0)).min().orElse(0);
      double maxX = zone.polygon().stream().mapToDouble(p -> p.get(0)).max().orElse(0);
      double minY = zone.polygon().stream().mapToDouble(p -> p.get(1)).min().orElse(0);
      double maxY = zone.polygon().stream().mapToDouble(p -> p.get(1)).max().orElse(0);
      zones.add(
          new RouteJudge.ZoneInfo(
              zone.id(),
              zone.label(),
              zone.kind(),
              zone.id().equals("staff-only") || "exit".equals(zone.kind()),
              List.of((int) Math.floor(minX), (int) Math.floor(maxX - 1e-6)),
              List.of((int) Math.floor(minY), (int) Math.floor(maxY - 1e-6))));
    }

    int answered = 0;
    for (String label :
        List.of(
            RouteDemoData.ROUTINE_TOILET,
            RouteDemoData.OTHER_ROOM,
            RouteDemoData.BACK_AND_FORTH,
            RouteDemoData.NIGHT_STAIRS)) {
      Trip trip = trips.get(label);
      // 실제 서비스처럼, 오늘의 다른 시연 이동은 평소 기록에 넣지 않는다
      List<Trip> history =
          ordered.stream()
              .filter(t -> t.startedAt().isBefore(trip.startedAt()))
              .filter(t -> t.startedAt().isBefore(NOW.minus(Duration.ofHours(12))))
              .toList();
      RouteFacts facts = calculator.compute(trip, history);
      byte[] png =
          RouteMapRenderer.render(
              RouteDemoData.layout(), RouteJudgmentService.pastPaths(history), trip.path());
      RouteJudge.Input input =
          new RouteJudge.Input(
              trip,
              facts,
              RouteJudgmentService.homeZone(history),
              calculator.similar(trip, history, 5).stream()
                  .map(
                      past ->
                          new RouteJudge.PastTrip(
                              past.startedAt().atZone(RouteDemoData.ZONE).toLocalDate().toString(),
                              past.startedAt()
                                  .atZone(RouteDemoData.ZONE)
                                  .toLocalTime()
                                  .toString()
                                  .substring(0, 5),
                              past.timeSlot().code(),
                              past.toZone(),
                              past.lengthM(),
                              past.cells()))
                  .toList(),
              zones,
              List.of(),
              png);

      long startedAt = System.nanoTime();
      RouteJudge.Verdict verdict = judge.judge(input);
      Map<String, Object> report = new LinkedHashMap<>();
      report.put("case", label);
      report.put("model", model);
      report.put("routineWithoutGms", facts.routine());
      report.put("elapsedMs", (System.nanoTime() - startedAt) / 1_000_000);
      report.put("verdict", verdict);
      report.put("facts", facts);
      Files.write(OUT.resolve(label + ".png"), png);
      Files.writeString(
          OUT.resolve(label + ".json"),
          json.writerWithDefaultPrettyPrinter().writeValueAsString(report),
          StandardCharsets.UTF_8);
      if (!verdict.failed()) {
        answered++;
      }
    }
    assertThat(answered).as("GMS 가 형식에 맞게 답한 시나리오 수").isEqualTo(4);
  }

  /** 환경 변수 우선, 없으면 .env, 그것도 없으면 기본값 */
  private static String setting(String name, Map<String, String> dotEnv, String fallback) {
    String fromEnv = System.getenv(name);
    if (fromEnv != null && !fromEnv.isBlank()) {
      return fromEnv;
    }
    String fromFile = dotEnv.get(name);
    return fromFile != null && !fromFile.isBlank() ? fromFile : fallback;
  }

  /** KEY=VALUE 줄만 읽는다. 따옴표는 벗긴다. 파일이 없으면 빈 값 */
  private static Map<String, String> readDotEnv(Path path) throws IOException {
    Map<String, String> values = new HashMap<>();
    if (!Files.exists(path)) {
      return values;
    }
    for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
      String trimmed = line.strip();
      int eq = trimmed.indexOf('=');
      if (trimmed.isEmpty() || trimmed.startsWith("#") || eq <= 0) {
        continue;
      }
      String value = trimmed.substring(eq + 1).strip();
      if (value.length() >= 2
          && (value.startsWith("\"") && value.endsWith("\"")
              || value.startsWith("'") && value.endsWith("'"))) {
        value = value.substring(1, value.length() - 1);
      }
      values.put(trimmed.substring(0, eq).strip(), value);
    }
    return values;
  }
}
