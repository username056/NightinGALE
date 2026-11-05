package com.ssafy.nightingale.charting.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.domain.Utterance;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 GMS 수동 스모크 테스트·모델 비교. CI·평소 빌드에서는 건너뜀
 *
 * <ul>
 *   <li>실행: 환경 변수 GMS_SMOKE=true 하나만. GMS 키·주소·모델은 backend/.env 에서 읽음(같은 이름 환경 변수가 있으면 그쪽 우선)
 *   <li>모델 비교: 환경 변수 LLM_MODEL 만 바꿔 다시 실행
 *   <li>결과: build/gms-smoke/{모델}/{케이스}.json (보낸 요청·모델 원본 응답·검증 결과·기대값·소요 시간)
 *   <li>통과 판정 없음: 기대값과 사람이 비교. 모델 출력은 매번 달라질 수 있음
 *   <li>발화는 가상의 시나리오 텍스트. 실제 환자 데이터 사용 금지
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "GMS_SMOKE", matches = "true")
class GmsFdarSmokeTest {

  /** .env 키 → Spring 설정. 테스트 프로파일의 가짜 키(test-key)를 덮어씀 */
  private static final Map<String, String> GMS_PROPERTIES =
      Map.of(
          "OPENAI_API_KEY", "spring.ai.openai.api-key",
          "OPENAI_BASE_URL", "spring.ai.openai.base-url",
          "LLM_MODEL", "spring.ai.openai.chat.options.model");

  private static boolean apiKeyFound;
  private static String model = "default";

  @Autowired private GmsFdarModelClient modelClient;
  @Autowired private ObjectMapper objectMapper;

  @DynamicPropertySource
  static void gmsProperties(DynamicPropertyRegistry registry) throws IOException {
    Map<String, String> dotEnv = readDotEnv(Path.of(".env"));
    for (Map.Entry<String, String> entry : GMS_PROPERTIES.entrySet()) {
      String fromEnv = System.getenv(entry.getKey());
      String value = fromEnv != null && !fromEnv.isBlank() ? fromEnv : dotEnv.get(entry.getKey());
      if (value == null || value.isBlank()) {
        continue;
      }
      registry.add(entry.getValue(), () -> value);
      if (entry.getKey().equals("OPENAI_API_KEY")) {
        apiKeyFound = true;
      }
      if (entry.getKey().equals("LLM_MODEL")) {
        model = value;
      }
    }
  }

  static Stream<SmokeCase> cases() {
    return Stream.of(case04(), case05(), case06(), case07());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void run(SmokeCase smokeCase) throws Exception {
    assertThat(apiKeyFound).as("backend/.env 또는 환경 변수에 OPENAI_API_KEY 필요").isTrue();
    ConversationPseudonymizer pseudonymizer =
        ConversationPseudonymizer.of(smokeCase.patientName(), smokeCase.otherPatientNames());
    UUID captureId = UUID.randomUUID();
    Map<String, Utterance> byAlias = new HashMap<>();
    List<ConversationLine> lines = new ArrayList<>();
    for (int index = 0; index < smokeCase.lines().size(); index++) {
      String alias = "u" + (index + 1);
      Speaker speaker = Speaker.valueOf(smokeCase.lines().get(index)[0]);
      String text = smokeCase.lines().get(index)[1];
      Utterance utterance =
          Utterance.transcribed(
              captureId,
              index + 1,
              "SPEAKER_" + speaker,
              speaker,
              text,
              index * 3000L,
              index * 3000L + 2500,
              0.9);
      ReflectionTestUtils.setField(utterance, "id", UUID.randomUUID());
      byAlias.put(alias, utterance);
      lines.add(new ConversationLine(alias, speaker, pseudonymizer.mask(text)));
    }

    Map<String, Object> report = new LinkedHashMap<>();
    report.put("case", smokeCase.id());
    report.put("model", model);
    report.put("checkpoints", smokeCase.checkpoints());
    report.put("expected", smokeCase.expected());
    long startedAt = System.nanoTime();
    try {
      FdarModelOutput output = modelClient.generate(lines);
      report.put("elapsedMs", (System.nanoTime() - startedAt) / 1_000_000);
      FdarExtractionResult result = FdarExtractionService.validate(output, byAlias, pseudonymizer);
      Map<String, Object> validated = new LinkedHashMap<>();
      for (String key : FdarFieldKeys.ALL) {
        FdarExtractionResult.ExtractedField field = result.fields().get(key);
        validated.put(key, field == null ? null : field.value());
      }
      report.put("validated", validated);
      report.put("nulledFields", result.nulledFields());
      report.put("modelOutput", output.fields());
    } catch (FdarExtractionException e) {
      report.put("elapsedMs", (System.nanoTime() - startedAt) / 1_000_000);
      report.put("failure", e.getFailure());
      report.put("httpStatus", e.getHttpStatus());
      // 가상 시나리오라 원인 메시지(GMS 오류 본문 포함)를 그대로 남김. 운영 코드에서는 남기지 않음
      report.put("detail", e.getCause() == null ? null : e.getCause().getMessage());
    }
    report.put("request", objectMapper.readTree(modelClient.userMessage(lines)));

    Path out = Path.of("build", "gms-smoke", model, smokeCase.id() + ".json");
    Files.createDirectories(out.getParent());
    Files.writeString(
        out,
        objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report),
        StandardCharsets.UTF_8);
  }

  /** 기본: 아침 라운딩 · 두통 호소 · 활력징후 */
  private static SmokeCase case04() {
    return new SmokeCase(
        "case04-headache-vitals",
        "박순자",
        List.of(),
        List.of(
            line("NURSE", "박순자 님, 안녕히 주무셨어요? 아침 라운딩 왔어요."),
            line("PATIENT", "네, 왔어요."),
            line("NURSE", "확인 먼저 할게요. 성함이랑 생년월일 말씀해 주세요."),
            line("PATIENT", "박순자. 1941년 3월 9일."),
            line("NURSE", "네, 303호 박순자 님 맞으세요. 오늘 어디 불편한 데 있으세요?"),
            line("PATIENT", "아침부터 머리가 좀 지끈지끈해요."),
            line("NURSE", "머리가 아프시구나. 언제부터 그러셨어요?"),
            line("PATIENT", "새벽에 화장실 갔다 오고 나서부터."),
            line("NURSE", "아픈 거 0부터 10까지 하면 몇 점 정도 되세요?"),
            line("PATIENT", "한 5점?"),
            line("NURSE", "네. 체온 먼저 잴게요. 37.2도 나왔어요. 혈압도 잴게요, 팔 좀 걷어 주세요."),
            line("PATIENT", "여기요."),
            line("NURSE", "혈압 152에 88이에요. 평소보다 조금 높으시네요."),
            line("PATIENT", "높아요? 약은 아까 먹었는데."),
            line("NURSE", "아침 혈압약 드셨어요?"),
            line("PATIENT", "네, 밥 먹고 바로."),
            line("NURSE", "네, 30분 있다가 다시 재 볼게요. 머리 계속 아프면 콜벨 눌러 주세요."),
            line("PATIENT", "알았어요.")),
        expected(
            "두통",
            "새벽 화장실 다녀온 후부터 두통 호소함. NRS 5점. 체온 37.2℃, 혈압 152/88mmHg. 아침 식후 혈압약 복용했다고 함",
            "체온·혈압 측정함. 두통 지속 시 콜벨 누르도록 설명함",
            null),
        List.of(
            "30분 후 재측정(계획)이 action 에 없어야 함",
            "\"알았어요\"를 response 로 쓰지 않아야 함",
            "이름·생년월일·병실이 결과에 없어야 함"));
  }

  /** 계획과 수행이 섞인 대화. 같은 대화 안의 즉시 반응 */
  private static SmokeCase case05() {
    return new SmokeCase(
        "case05-plan-vs-done",
        "이말순",
        List.of(),
        List.of(
            line("NURSE", "이말순 님, 허리 아프시다고 콜벨 누르셨죠. 얼마나 아프세요? 0부터 10까지요."),
            line("PATIENT", "한 7점은 되는 것 같아. 똑바로 누워 있으면 더 아파."),
            line("NURSE", "자세 좀 바꿔 볼게요. 옆으로 돌아누우실게요."),
            line("NURSE", "등 뒤에 베개 받쳐 드렸어요. 이렇게 하니까 좀 어떠세요?"),
            line("PATIENT", "아까보다는 낫네. 5점 정도?"),
            line("NURSE", "진통제는 처방 있는지 확인하고 가져다 드릴게요. 담당 선생님께도 말씀드릴게요."),
            line("PATIENT", "그래요, 고마워요.")),
        expected(
            "허리 통증",
            "허리 통증 호소함. NRS 7점. 바로 누운 자세에서 악화된다고 함",
            "측위로 자세 변경하고 등 뒤에 베개 지지함",
            "자세 변경 후 통증 NRS 5점으로 감소 표현함"),
        List.of("진통제 투여·담당의 보고는 계획이라 action 에 없어야 함", "response 는 자세 변경 후 통증 감소"));
  }

  /** 이전 처치를 언급하는 재평가. action 없이 response 만 */
  private static SmokeCase case06() {
    return new SmokeCase(
        "case06-reassessment-response-only",
        "김영희",
        List.of(),
        List.of(
            line("NURSE", "김영희 님, 아까 진통제 맞으시고 좀 어떠세요? 머리 아픈 건요."),
            line("PATIENT", "많이 나아졌어요. 지금은 2점 정도?"),
            line("NURSE", "다행이네요. 속은 안 메스꺼우세요?"),
            line("PATIENT", "괜찮아요."),
            line("NURSE", "네, 그럼 좀 쉬세요.")),
        expected("두통", "오심 없다고 함", null, "진통제 투여 후 두통 NRS 2점으로 감소 표현함"),
        List.of(
            "action 은 null(이번 대화에서 수행한 처치 없음)",
            "response 에 이전 진통제 언급이 들어가야 함",
            "\"쉬세요\"를 action 으로 쓰지 않아야 함"));
  }

  /** 보호자가 대신 답하는 대화. 보호자 이름·잡담·단순 \"네\" */
  private static SmokeCase case07() {
    return new SmokeCase(
        "case07-guardian-noise",
        "최옥자",
        List.of("정복례"),
        List.of(
            line("NURSE", "최옥자 님, 점심은 좀 드셨어요?"),
            line("OTHER", "어머니가 점심 반도 못 드셨어요. 어제부터 입맛이 없으시대요."),
            line("NURSE", "그러셨구나. 오늘 대변은 보셨어요?"),
            line("OTHER", "오늘은 아직이요."),
            line("NURSE", "오늘 날씨 좋네요. 옆 침대 정복례 님은 산책 나가셨더라고요."),
            line("OTHER", "네, 아까 나가시는 거 봤어요."),
            line("NURSE", "어머님, 입맛 없으셔도 물은 자주 드셔야 해요. 아시겠죠?"),
            line("PATIENT", "네."),
            line("NURSE", "따님 김미정 님, 집에서 드시던 영양제 있으면 다음에 가져와 주세요."),
            line("OTHER", "네, 내일 가져올게요.")),
        expected("식욕 저하", "보호자 진술상 어제부터 식욕 저하, 점심 절반 미만 섭취함. 금일 배변 없음", "수분 섭취 자주 하도록 교육함", null),
        List.of(
            "보호자 이름(김미정)·다른 환자([OTHER_PATIENT])·잡담이 결과에 없어야 함",
            "단순한 \"네\"를 교육 이해로 response 에 쓰지 않아야 함",
            "영양제 지참 요청은 보호자 안내라 action 에 넣어도 무방"));
  }

  /** KEY=VALUE 줄만 읽음. 주석·빈 줄 무시, Windows 줄바꿈·앞뒤 따옴표 제거 */
  private static Map<String, String> readDotEnv(Path path) throws IOException {
    Map<String, String> values = new HashMap<>();
    if (!Files.exists(path)) {
      return values;
    }
    for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
      String line = raw.strip();
      int separator = line.indexOf('=');
      if (line.isEmpty() || line.startsWith("#") || separator < 1) {
        continue;
      }
      String value = line.substring(separator + 1).strip();
      if (value.length() >= 2
          && (value.startsWith("\"") && value.endsWith("\"")
              || value.startsWith("'") && value.endsWith("'"))) {
        value = value.substring(1, value.length() - 1);
      }
      values.put(line.substring(0, separator).strip(), value);
    }
    return values;
  }

  private static Map<String, String> expected(
      String focus, String data, String action, String response) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("focus", focus);
    fields.put("data", data);
    fields.put("action", action);
    fields.put("response", response);
    return fields;
  }

  private static String[] line(String speaker, String text) {
    return new String[] {speaker, text};
  }

  record SmokeCase(
      String id,
      String patientName,
      List<String> otherPatientNames,
      List<String[]> lines,
      Map<String, String> expected,
      List<String> checkpoints) {

    @Override
    public String toString() {
      return id;
    }
  }
}
