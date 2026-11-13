package com.ssafy.nightingale.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** GMS 응답 파싱·과반 결정·그림 거절 대응. GMS 는 부르지 않고 응답을 가짜로 넣는다. */
class GmsRouteJudgeTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static final String SAME =
      "{\"different\":false,\"type\":\"NONE\",\"where\":\"\",\"evidence\":[],\"note\":\"\"}";
  private static final String NEW_DESTINATION =
      "{\"different\":true,\"type\":\"NEW_DESTINATION\",\"where\":\"복도에서 222호 쪽으로\","
          + "\"evidence\":[\"newCells\",\"usualDestinations\"],\"note\":\"평소 가지 않던 222호로 이동함\"}";
  private static final String BACK_AND_FORTH =
      "{\"different\":true,\"type\":\"BACK_AND_FORTH\",\"where\":\"복도\","
          + "\"evidence\":[\"reversals\"],\"note\":\"복도에서 되돌아오기를 반복함\"}";

  /** 준비한 응답을 차례로 돌려주는 가짜 GMS. 받은 요청도 적어 둔다 */
  private static final class Scripted implements GmsRouteJudge.Asker {
    final List<Object> answers;
    final List<Boolean> sentImage = new ArrayList<>();
    final List<String> sentJson = new ArrayList<>();

    Scripted(Object... answers) {
      this.answers = new ArrayList<>(List.of(answers));
    }

    @Override
    public String ask(String userJson, byte[] png) {
      sentImage.add(png != null);
      sentJson.add(userJson);
      Object next = answers.remove(0);
      if (next instanceof RuntimeException failure) {
        throw failure;
      }
      return (String) next;
    }
  }

  private static GmsRouteJudge judge(GmsRouteJudge.Asker asker) {
    return new GmsRouteJudge(asker, JSON, 3, "test-model");
  }

  private static RouteJudge.Input input(byte[] png) {
    Trip trip =
        new Trip(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "P-SECRET-0001",
            Instant.parse("2026-11-12T18:12:00Z"),
            Instant.parse("2026-11-12T18:12:30Z"),
            TimeSlot.NIGHT,
            "room-101",
            "stairs",
            List.of("room-101", "corridor", "stairs"),
            21.3,
            List.of("9,3", "10,4", "11,5"),
            List.of(List.of(9.5, 3.0), List.of(10.2, 4.1), List.of(11.0, 5.2)),
            true);
    RouteFacts facts =
        new RouteFacts(
            "03:12",
            "night",
            21.3,
            30,
            "room-101",
            "stairs",
            List.of("room-101", "corridor", "stairs"),
            14,
            160,
            80,
            List.of(new RouteFacts.Destination("toilet", 60, 14)),
            0,
            0,
            0,
            null,
            9,
            List.of("0,8", "-1,7"),
            0,
            0);
    return new RouteJudge.Input(trip, facts, "room-101", List.of(), List.of(), List.of(), png);
  }

  @Test
  void twoDifferentAnswersDecideWithoutAThirdCall() {
    Scripted gms = new Scripted(NEW_DESTINATION, NEW_DESTINATION, SAME);

    RouteJudge.Verdict verdict = judge(gms).judge(input(null));

    assertThat(verdict.failed()).isFalse();
    assertThat(verdict.different()).isTrue();
    assertThat(verdict.type()).isEqualTo(RouteDeviationType.NEW_DESTINATION);
    assertThat(verdict.note()).isEqualTo("평소 가지 않던 222호로 이동함");
    assertThat(verdict.evidence()).containsExactly("newCells", "usualDestinations");
    assertThat(verdict.votes()).isEqualTo(2);
    assertThat(verdict.votesDifferent()).isEqualTo(2);
    assertThat(gms.answers).as("과반이 정해져 세 번째는 묻지 않는다").hasSize(1);
  }

  @Test
  void majoritySaysSame() {
    Scripted gms = new Scripted(NEW_DESTINATION, SAME, SAME);

    RouteJudge.Verdict verdict = judge(gms).judge(input(null));

    assertThat(verdict.different()).isFalse();
    assertThat(verdict.type()).isNull();
    assertThat(verdict.votes()).isEqualTo(3);
    assertThat(verdict.votesDifferent()).isEqualTo(1);
  }

  @Test
  void theMostCommonTypeWinsAmongDifferentAnswers() {
    Scripted gms = new Scripted(BACK_AND_FORTH, "not json", NEW_DESTINATION);

    RouteJudge.Verdict verdict = judge(gms).judge(input(null));

    assertThat(verdict.different()).isTrue();
    assertThat(verdict.type()).as("같은 수면 먼저 나온 종류").isEqualTo(RouteDeviationType.BACK_AND_FORTH);
    assertThat(verdict.votes()).isEqualTo(2);
  }

  @Test
  void failsWhenNoAnswerIsUsable() {
    Scripted gms = new Scripted("", "{\"different\":\"yes\"}", new IllegalStateException("down"));

    RouteJudge.Verdict verdict = judge(gms).judge(input(null));

    assertThat(verdict.failed()).isTrue();
    assertThat(verdict.votes()).isZero();
  }

  @Test
  void oneUsableAnswerOutOfThreeStillDecides() {
    Scripted gms = new Scripted(new IllegalStateException("timeout"), "oops", NEW_DESTINATION);

    RouteJudge.Verdict verdict = judge(gms).judge(input(null));

    assertThat(verdict.failed()).isFalse();
    assertThat(verdict.different()).isTrue();
    assertThat(verdict.votes()).isEqualTo(1);
  }

  /** 근거가 계산한 사실 이름이 아니면 버리고, 남는 근거가 없으면 그 응답은 세지 않는다 */
  @Test
  void answerWithoutKnownEvidenceIsNotCounted() {
    GmsRouteJudge judge = judge(new Scripted());

    assertThat(
            judge.parse(
                "{\"different\":true,\"type\":\"DETOUR\",\"where\":\"x\","
                    + "\"evidence\":[\"myGuess\"],\"note\":\"돌아서 감\"}"))
        .isNull();
    GmsRouteJudge.Vote kept =
        judge.parse(
            "{\"different\":true,\"type\":\"DETOUR\",\"where\":\"x\","
                + "\"evidence\":[\"myGuess\",\"usualLengthM\",\"usualLengthM\"],\"note\":\"돌아서 감\"}");
    assertThat(kept).isNotNull();
    assertThat(kept.evidence()).containsExactly("usualLengthM");
  }

  @Test
  void unknownTypeIsNotCounted() {
    assertThat(
            judge(new Scripted())
                .parse(
                    "{\"different\":true,\"type\":\"WANDERING\",\"where\":\"\","
                        + "\"evidence\":[\"newCells\"],\"note\":\"x\"}"))
        .isNull();
  }

  /** 진단명이 섞인 문구는 버린다(판정은 남기고, 부르는 쪽이 기본 문구를 쓴다) */
  @Test
  void noteWithADiagnosisWordIsDropped() {
    GmsRouteJudge.Vote vote =
        judge(new Scripted())
            .parse(
                "```json\n{\"different\":true,\"type\":\"NEW_DESTINATION\",\"where\":\"복도\","
                    + "\"evidence\":[\"newCells\"],\"note\":\"배회로 보이는 이동임\"}\n```");

    assertThat(vote).isNotNull();
    assertThat(vote.type()).isEqualTo(RouteDeviationType.NEW_DESTINATION);
    assertThat(vote.note()).isNull();
    assertThat(vote.where()).isEqualTo("복도");
  }

  /** GMS 가 그림을 거절하면(4xx) 같은 물음을 글만으로 다시 하고, 그 뒤로는 그림을 보내지 않는다 */
  @Test
  void fallsBackToTextWhenTheImageIsRejected() {
    com.openai.errors.OpenAIServiceException rejected =
        org.mockito.Mockito.mock(com.openai.errors.BadRequestException.class);
    org.mockito.Mockito.when(rejected.statusCode()).thenReturn(400);
    Scripted gms = new Scripted(rejected, NEW_DESTINATION, NEW_DESTINATION, SAME, SAME);
    GmsRouteJudge judge = judge(gms);
    byte[] png = {1, 2, 3};

    RouteJudge.Verdict first = judge.judge(input(png));
    RouteJudge.Verdict second = judge.judge(input(png));

    assertThat(first.different()).isTrue();
    assertThat(first.withImage()).isFalse();
    assertThat(second.different()).isFalse();
    assertThat(gms.sentImage).containsExactly(true, false, false, false, false);
  }

  /** 인증·한도 오류는 그림 탓이 아니므로 그림을 끄지 않는다 */
  @Test
  void keepsSendingTheImageAfterARateLimit() {
    com.openai.errors.OpenAIServiceException limited =
        org.mockito.Mockito.mock(com.openai.errors.RateLimitException.class);
    org.mockito.Mockito.when(limited.statusCode()).thenReturn(429);
    Scripted gms = new Scripted(limited, SAME, SAME);

    RouteJudge.Verdict verdict = judge(gms).judge(input(new byte[] {1}));

    assertThat(verdict.different()).isFalse();
    assertThat(verdict.withImage()).isTrue();
    assertThat(gms.sentImage).containsExactly(true, true, true);
  }

  /** GMS 에는 환자 ID 가 가지 않고, 사실·칸·구역만 간다 */
  @Test
  void userMessageCarriesFactsButNoPatientId() {
    Scripted gms = new Scripted(SAME, SAME);

    judge(gms).judge(input(null));

    String sent = gms.sentJson.get(0);
    assertThat(sent).doesNotContain("P-SECRET-0001");
    JsonNode root = JSON.readTree(sent);
    assertThat(root.get("trip").get("start").asString()).isEqualTo("03:12");
    assertThat(root.get("trip").get("cells").size()).isEqualTo(3);
    assertThat(root.get("facts").get("newCells").asInt()).isEqualTo(9);
    assertThat(root.get("patient").get("homeZone").asString()).isEqualTo("room-101");
    assertThat(root.get("hasImage").booleanValue()).isFalse();
  }

  @Test
  void longCellListsAreThinnedKeepingBothEnds() {
    List<String> cells = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      cells.add(i + ",0");
    }

    List<String> thin = GmsRouteJudge.thin(cells);

    assertThat(thin).hasSize(GmsRouteJudge.MAX_CELLS);
    assertThat(thin.get(0)).isEqualTo("0,0");
    assertThat(thin.get(thin.size() - 1)).isEqualTo("299,0");
  }
}
