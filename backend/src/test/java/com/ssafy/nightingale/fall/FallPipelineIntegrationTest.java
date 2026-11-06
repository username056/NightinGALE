package com.ssafy.nightingale.fall;

import static com.ssafy.nightingale.fall.SensorBatchJson.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.fall.scoring.WindowScore;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.SafetyMessageTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 수신(FD-01) → 태그별 큐 → AI 점수(가짜) → 연속 판정·묶기 → 경보 저장·알림까지. 판정은 다른 스레드에서 돌아 결과를 기다려 확인한다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class FallPipelineIntegrationTest {

  private static final String TAG = "patient-tag-02";
  private static final Duration WAIT = Duration.ofSeconds(10);

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @MockitoBean private FallScorer fallScorer;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;

  private MockMvc mockMvc;
  private String bootId;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    bootId = UUID.randomUUID().toString();
    given(fallScorer.enabled()).willReturn(true);
  }

  @Test
  void consecutiveHighScoresBecomeOneFallSuspectAlertForTheLinkedPatient() throws Exception {
    jdbcTemplate.update(
        """
        INSERT INTO patient_link (emr_patient_id, device_id, linked_at)
        SELECT 'P-0003', id, now() - interval '1 hour' FROM device WHERE code = ?
        ON CONFLICT DO NOTHING
        """,
        TAG);
    given(fallScorer.score(any()))
        .willReturn(
            Optional.of(
                new WindowScore(
                    "test-model",
                    0.6,
                    0.9,
                    null,
                    List.of("ACCEL_CHANGE"),
                    new WindowScore.AccelQuality(0.0, 0.0))));

    // 6초(300샘플): 기본 5초 창 6개 → 2번째 창에서 경보, 나머지 4개는 같은 경보로 묶임
    send(batch(TAG, bootId, 1, 300));

    String eventId = TAG + ":" + bootId + ":260";
    awaitUntil(() -> "5".equals(nAlarms(eventId)));
    Map<String, Object> alert =
        jdbcTemplate.queryForMap(
            """
            SELECT type, status, source, tag_id, emr_patient_id, ward_id, payload::text AS payload
              FROM alert WHERE event_id = ?
            """,
            eventId);
    assertThat(alert)
        .containsEntry("type", "FALL_SUSPECT")
        .containsEntry("status", "OPEN")
        .containsEntry("source", "AUTO")
        .containsEntry("tag_id", TAG)
        .containsEntry("emr_patient_id", "P-0003");
    assertThat(alert.get("ward_id")).isNotNull();
    String payload = (String) alert.get("payload");
    String modelVersion = JsonPath.read(payload, "$.modelVersion");
    Double score = JsonPath.read(payload, "$.score");
    List<String> evidence = JsonPath.read(payload, "$.evidence");
    String zoneState = JsonPath.read(payload, "$.zoneState");
    String clockBasis = JsonPath.read(payload, "$.clockBasis");
    assertThat(clockBasis).isEqualTo("server");
    assertThat(modelVersion).isEqualTo("test-model");
    assertThat(score).isEqualTo(0.9);
    assertThat(evidence).containsExactly("ACCEL_CHANGE");
    assertThat(zoneState).isEqualTo("unknown");
    verify(realtimePublisher, timeout(WAIT.toMillis()))
        .broadcast(eq("ward-3"), eq(SafetyMessageTypes.SAFETY_EVENT_CREATED), any());
  }

  @Test
  void lowScoresRaiseNoAlert() throws Exception {
    given(fallScorer.score(any()))
        .willReturn(Optional.of(new WindowScore("test-model", 0.6, 0.1, null, List.of(), null)));

    send(batch(TAG, bootId, 1, 300));

    // 창 6개를 다 볼 때까지 기다린 뒤 경보가 없는지 확인
    verify(fallScorer, timeout(WAIT.toMillis()).times(6)).score(any());
    Integer alerts =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM alert WHERE event_id LIKE ?", Integer.class, "%" + bootId + "%");
    assertThat(alerts).isZero();
  }

  private void send(String body) throws Exception {
    mockMvc
        .perform(
            post("/api/internal/sensor-batches")
                .header("X-Service-Key", "test-gateway-service-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());
  }

  /** 경보에 묶인 경보 수. 경보가 아직 없으면 null */
  private String nAlarms(String eventId) {
    return jdbcTemplate
        .queryForList(
            "SELECT payload->>'nAlarms' FROM alert WHERE event_id = ?", String.class, eventId)
        .stream()
        .findFirst()
        .orElse(null);
  }

  /** 판정은 태그별 스레드에서 돌아 조건이 맞을 때까지 기다린다 */
  private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
    Instant deadline = Instant.now().plus(WAIT);
    while (Instant.now().isBefore(deadline)) {
      if (condition.getAsBoolean()) {
        return;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("판정 결과가 " + WAIT + " 안에 나오지 않음");
  }
}
