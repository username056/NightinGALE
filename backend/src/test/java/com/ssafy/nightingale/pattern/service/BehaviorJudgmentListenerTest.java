package com.ssafy.nightingale.pattern.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeastOnce;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.realtime.MessageTypes;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 판정 모듈 → 카드 연결. 판정 모듈의 시연 입구({@code /api/internal/dev/behavior/scenario})로 하락 시나리오를 돌리면 판정마다
 * {@code PatternJudgedEvent} 가 나가고, {@link BehaviorJudgmentListener} 가 받아 환자 병동에 {@code
 * pattern.detected} 를 보내고 메모리(스냅샷 patterns)에 둔다. 변화(change) 판정이 있어도 경보는 만들지 않는다.
 */
class BehaviorJudgmentListenerTest extends AbstractIntegrationTest {

  private static final String SCENARIO = "/api/internal/dev/behavior/scenario";
  private static final String REPLAY_KEY = "test-replay-service-key";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PatternStates patternStates;

  private MockMvc mockMvc;
  private String ward;
  private String patient;
  private UUID deviceId;
  private String tagCode;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    ward = "test-" + suffix;
    patient = "P-bhv-" + suffix;
    tagCode = "test-tag-bhv-" + suffix;
    deviceId = UUID.randomUUID();
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, '판정 병동')", ward);
    jdbcTemplate.update(
        "INSERT INTO device (id, code, kind) VALUES (?, ?, 'patient_tag')", deviceId, tagCode);
    EmrPatient admitted = admitted(patient);
    given(emrPatientClient.find(patient)).willReturn(Optional.of(admitted));
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(admitted));
  }

  @AfterEach
  void tearDown() {
    patternStates.clear();
    jdbcTemplate.update("DELETE FROM alert WHERE emr_patient_id = ?", patient);
    jdbcTemplate.update("DELETE FROM behavior_finding WHERE device_id = ?", deviceId);
    jdbcTemplate.update("DELETE FROM daily_mobility WHERE device_id = ?", deviceId);
    jdbcTemplate.update("DELETE FROM device WHERE id = ?", deviceId);
  }

  @Test
  void aJudgedDeclineShowsAsACardButRaisesNoAlert() throws Exception {
    String body =
        """
        {"tagId": "%s", "emrPatientId": "%s", "days": 14, "declineFromDay": 11}
        """
            .formatted(tagCode, patient);

    mockMvc
        .perform(
            post(SCENARIO)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ConfiguredServiceKeyAuthenticator.SERVICE_KEY_HEADER, REPLAY_KEY)
                .content(body))
        .andExpect(status().isOk());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM behavior_finding WHERE device_id = ? AND lower(level) = 'change'",
                Integer.class,
                deviceId))
        .as("시나리오가 변화(change) 판정을 냈어야 아래 '경보 없음'이 의미가 있다")
        .isPositive();

    assertThat(patternStates.byWard(ward))
        .as("판정 모듈의 마지막 판정이 카드 메모리(스냅샷 patterns)에 있다")
        .singleElement()
        .satisfies(
            f -> {
              assertThat(f.emrPatientId()).isEqualTo(patient);
              assertThat(f.item()).isEqualTo(PatternItem.GAIT_SPEED);
              assertThat(f.replay()).isTrue();
              assertThat(f.summary()).isNotBlank();
            });
    // 시나리오는 날짜 순으로 판정해 하락이 시작된 날부터 판정마다 카드 문구가 나간다
    then(realtimePublisher)
        .should(atLeastOnce())
        .broadcast(
            eq(ward),
            eq(MessageTypes.PATTERN_DETECTED),
            argThat(p -> p instanceof PatternFinding f && patient.equals(f.emrPatientId())));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert WHERE emr_patient_id = ?", Integer.class, patient))
        .as("이상행동 판정은 경보를 만들지 않는다(경보는 위험 구역 접근만)")
        .isZero();
  }

  private EmrPatient admitted(String id) {
    return new EmrPatient(
        id,
        ward,
        "환자 " + id,
        LocalDate.of(1940, 1, 1),
        "M",
        "305호",
        1,
        false,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
