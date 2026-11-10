package com.ssafy.nightingale.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternQuality;
import com.ssafy.nightingale.pattern.service.PatternStates;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.safety.SafetyMessageTypes;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 개발용 판정 입구(BHV-02·03). 넣은 판정이 EMR 명단으로 찾은 환자 병동에 {@code pattern.detected}(replay true)로 나가고 스냅샷
 * {@code patterns} 에 실리는지, 건별 결과와 모양 검사를 본다. 키 검사는 위치 입구와 같은 {@code /api/internal/dev/**} 규칙이라
 * {@code InternalApiSecurityTest} 가 덮는다.
 */
class DevPatternApiTest extends AbstractIntegrationTest {

  private static final String PATH = "/api/internal/dev/patterns";
  private static final String REPLAY_KEY = "test-replay-service-key";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private PatternStates patternStates;

  private MockMvc mockMvc;
  private String ward;
  private String patient;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    ward = "test-" + UUID.randomUUID().toString().substring(0, 8);
    patient = "P-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, '패턴 병동')", ward);
    EmrPatient admitted = admitted(patient);
    given(emrPatientClient.find(patient)).willReturn(Optional.of(admitted));
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(admitted));
  }

  @AfterEach
  void tearDown() {
    patternStates.clear();
    // 경보는 DB 에 남으므로 이 테스트 환자의 것만 지운다
    jdbcTemplate.update("DELETE FROM alert WHERE emr_patient_id = ?", patient);
  }

  @Test
  void aFindingGoesToThePatientsWardAndShowsInTheSnapshot() throws Exception {
    LocalDate today = LocalDate.now(PatternStates.HOSPITAL_ZONE);
    String body =
        """
        {"emrPatientId": "%s", "item": "gait_speed", "level": "change", "baseline": 0.92,
         "current": 0.71, "unit": "m/s", "startedOn": "%s", "days": 3}
        """
            .formatted(patient, today.minusDays(2));

    mockMvc
        .perform(postJson(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.received").value(1))
        .andExpect(jsonPath("$.published").value(1))
        .andExpect(jsonPath("$.results[0].emrPatientId").value(patient))
        .andExpect(jsonPath("$.results[0].item").value("gait_speed"))
        .andExpect(jsonPath("$.results[0].outcome").value("PUBLISHED"))
        .andExpect(jsonPath("$.results[0].alert").value("CREATED"));

    // change 라 경보도 생긴다: 웹 배너 문구는 카드와 같은 summary
    then(realtimePublisher)
        .should()
        .broadcast(
            eq(ward),
            eq(SafetyMessageTypes.SAFETY_EVENT_CREATED),
            argThat(
                p ->
                    p instanceof SafetyEventPayload e
                        && "pattern_change".equals(e.kind())
                        && patient.equals(e.emrPatientId())
                        && "305호".equals(e.roomLabel())
                        && "보행 속도 0.92 → 0.71 m/s, 3일째".equals(e.evidence())));
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT type, source, event_id FROM alert WHERE emr_patient_id = ?", patient))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.get("type")).isEqualTo("BEHAVIOR");
              assertThat(row.get("source")).isEqualTo("REPLAY");
              assertThat((String) row.get("event_id")).startsWith("behavior-replay:");
            });

    then(realtimePublisher)
        .should()
        .broadcast(
            eq(ward),
            eq(MessageTypes.PATTERN_DETECTED),
            argThat(
                p ->
                    p instanceof PatternFinding f
                        && f.emrPatientId().equals(patient)
                        && f.item() == PatternItem.GAIT_SPEED
                        && f.level() == PatternLevel.CHANGE
                        && f.quality() == PatternQuality.OK
                        && today.equals(f.judgedFor())
                        && f.replay()
                        && "보행 속도 0.92 → 0.71 m/s, 3일째".equals(f.summary())));

    mockMvc
        .perform(get("/api/wards/" + ward + "/snapshot").header("Authorization", token(ward)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.patterns.length()").value(1))
        .andExpect(jsonPath("$.patterns[0].emrPatientId").value(patient))
        .andExpect(jsonPath("$.patterns[0].item").value("gait_speed"))
        .andExpect(jsonPath("$.patterns[0].level").value("change"))
        .andExpect(jsonPath("$.patterns[0].baseline").value(0.92))
        .andExpect(jsonPath("$.patterns[0].startedOn").value(today.minusDays(2).toString()))
        .andExpect(jsonPath("$.patterns[0].judgedFor").value(today.toString()))
        .andExpect(jsonPath("$.patterns[0].quality").value("ok"))
        .andExpect(jsonPath("$.patterns[0].summary").value("보행 속도 0.92 → 0.71 m/s, 3일째"))
        .andExpect(jsonPath("$.patterns[0].replay").value(true))
        .andExpect(jsonPath("$.openEvents.length()").value(1))
        .andExpect(jsonPath("$.openEvents[0].kind").value("pattern_change"))
        .andExpect(jsonPath("$.openEvents[0].status").value("open"))
        .andExpect(jsonPath("$.openEvents[0].evidence").value("보행 속도 0.92 → 0.71 m/s, 3일째"));
  }

  /** 같은 판정 ID 로 다시 넣으면 카드 문구는 다시 나가지만 경보는 하나뿐이다. 판정 ID 를 바꾸면(리허설 다시) 새 경보 */
  @Test
  void theSameFindingIdRaisesTheAlertOnlyOnce() throws Exception {
    String once = finding(patient).replace("{", "{\"findingId\": \"rehearsal-1\", ");

    mockMvc
        .perform(postJson(once))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].alert").value("CREATED"));
    mockMvc
        .perform(postJson(once))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].outcome").value("PUBLISHED"))
        .andExpect(jsonPath("$.results[0].alert").value("DUPLICATE"));
    mockMvc
        .perform(postJson(once.replace("rehearsal-1", "rehearsal-2")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].alert").value("CREATED"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert WHERE emr_patient_id = ?", Integer.class, patient))
        .isEqualTo(2);
  }

  @Test
  void anArrayReportsEachItemAndKeepsAGivenSummary() throws Exception {
    String body =
        "["
            + """
            {"emrPatientId": "%s", "item": "activity_range", "level": "watch", "baseline": 420,
             "current": 180, "unit": "m", "startedOn": "2026-11-08", "days": 2,
             "summary": "총 이동 거리 420 → 180 m, 2일째"}
            """
                .formatted(patient)
            + ","
            + finding("P-unknown-" + UUID.randomUUID().toString().substring(0, 8))
            + "]";

    mockMvc
        .perform(postJson(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.received").value(2))
        .andExpect(jsonPath("$.published").value(1))
        .andExpect(jsonPath("$.results[0].outcome").value("PUBLISHED"))
        .andExpect(jsonPath("$.results[0].alert").value("NONE"))
        .andExpect(jsonPath("$.results[1].outcome").value("DROPPED_UNKNOWN_PATIENT"))
        .andExpect(jsonPath("$.results[1].alert").value("NONE"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert WHERE emr_patient_id = ?", Integer.class, patient))
        .as("주의(watch)는 경보가 아니다")
        .isZero();

    assertThat(patternStates.byWard(ward))
        .singleElement()
        .satisfies(
            f -> {
              assertThat(f.level()).isEqualTo(PatternLevel.WATCH);
              assertThat(f.summary()).isEqualTo("총 이동 거리 420 → 180 m, 2일째");
            });
  }

  @Test
  void aMalformedItemRejectsTheWholeRequestWithoutStoringAnything() throws Exception {
    String missingLevel =
        """
        {"emrPatientId": "%s", "item": "gait_speed", "current": 0.7, "unit": "m/s",
         "startedOn": "2026-11-08", "days": 1}
        """
            .formatted(patient);

    mockMvc
        .perform(postJson("[" + finding(patient) + "," + missingLevel + "]"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details").value(containsString("[1] level: ")));

    assertThat(patternStates.byWard(ward)).as("앞의 멀쩡한 건도 넣지 않는다").isEmpty();
  }

  @Test
  void bodiesThatAreNotAFindingAreRejected() throws Exception {
    String badLevel = finding(patient).replace("\"change\"", "\"bogus\"");
    String zeroDays = finding(patient).replace("\"days\": 3", "\"days\": 0");
    String badDate = finding(patient).replace("\"2026-11-08\"", "\"11/08\"");
    for (String body : new String[] {badLevel, zeroDays, badDate, "[]", "123", "[1]"}) {
      mockMvc
          .perform(postJson(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }
    assertThat(patternStates.byWard(ward)).isEmpty();
  }

  private static String finding(String emrPatientId) {
    return """
        {"emrPatientId": "%s", "item": "gait_speed", "level": "change", "baseline": 0.92,
         "current": 0.71, "unit": "m/s", "startedOn": "2026-11-08", "days": 3}
        """
        .formatted(emrPatientId);
  }

  private static MockHttpServletRequestBuilder postJson(String body) {
    return post(PATH)
        .contentType(MediaType.APPLICATION_JSON)
        .header(ConfiguredServiceKeyAuthenticator.SERVICE_KEY_HEADER, REPLAY_KEY)
        .content(body);
  }

  private String token(String wardCode) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef("N-001", "간호사", "NURSE", wardCode, Shift.DAY), Instant.now())
            .value();
  }

  private EmrPatient admitted(String id) {
    return new EmrPatient(
        id,
        ward,
        "환자 " + id,
        LocalDate.of(1940, 1, 1),
        "F",
        "305호",
        1,
        false,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
