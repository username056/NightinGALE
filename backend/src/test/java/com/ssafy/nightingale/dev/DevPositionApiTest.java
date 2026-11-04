package com.ssafy.nightingale.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.PositionIngestService;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 가짜 위치 입구(API-09). 넣은 위치가 실제 위치와 같은 처리(태그 장치의 병동, 환자 연결, 버리는 규칙)를 거쳐 {@code replay=true} 로 나가고, 건별
 * 결과를 돌려주며, 모양이 틀리면 400 으로 거절하는지 본다. 키 검사(401·403)는 {@code InternalApiSecurityTest}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DevPositionApiTest {

  private static final String PATH = "/api/internal/dev/positions";
  private static final String REPLAY_KEY = "test-replay-service-key";
  private static final long MEASURED_AT_MS = 1730000000123L;

  @Autowired private WebApplicationContext context;
  @Autowired private DeviceService deviceService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private PositionIngestService ingestService;
  @Autowired private LivePositions livePositions;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void aFakePositionGoesThroughTheRealIngestAndIsMarkedAsReplay() throws Exception {
    String code = newTag("ward-3").getCode();

    mockMvc
        .perform(postJson(position(code, "patient_tag", 3.12, 1.80, "corridor", MEASURED_AT_MS)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.received").value(1))
        .andExpect(jsonPath("$.published").value(1))
        .andExpect(jsonPath("$.results[0].targetId").value(code))
        .andExpect(jsonPath("$.results[0].outcome").value("PUBLISHED"));

    then(realtimePublisher)
        .should()
        .broadcast(
            eq("ward-3"),
            eq(MessageTypes.POSITION_UPDATED),
            argThat(
                p ->
                    p instanceof PositionUpdated u
                        && u.targetId().equals(code)
                        && u.replay()
                        && u.emrPatientId() == null
                        && u.x() == 3.12
                        && "corridor".equals(u.zoneId())));
    assertThat(livePositions.lastOf(code)).map(PositionUpdated::replay).contains(true);

    // 환자를 연결하면 실제 위치처럼 다음 재생 위치에 환자가 붙는다
    String patient = "P-" + UUID.randomUUID().toString().substring(0, 8);
    patientLinkService.link(code, patient);
    ingestService.syncPatientLinks(Instant.now());

    mockMvc
        .perform(
            postJson(position(code, "patient_tag", 3.20, 1.85, "corridor", MEASURED_AT_MS + 1000)))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.results[0].outcome")
                .value(
                    org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is("PUBLISHED"),
                        org.hamcrest.Matchers.is("STORED"))));
    assertThat(livePositions.lastOf(code))
        .as("500ms 안이면 메모리만 갱신(STORED)되지만 환자는 붙어 있다")
        .hasValueSatisfying(
            last -> {
              assertThat(last.emrPatientId()).isEqualTo(patient);
              assertThat(last.x()).isEqualTo(3.20);
              assertThat(last.replay()).isTrue();
            });
  }

  @Test
  void anArrayReportsTheOutcomeOfEachItemInOrder() throws Exception {
    String code = newTag("ward-3").getCode();
    String body =
        "["
            + position(code, "patient_tag", 1.0, 1.0, "corridor", MEASURED_AT_MS)
            + ","
            + position("no-such-tag", "patient_tag", 1.0, 1.0, "corridor", MEASURED_AT_MS)
            + ","
            + position("nurse1", "nurse_phone", 1.0, 1.0, "corridor", MEASURED_AT_MS)
            + ","
            + position(code, "patient_tag", 1.0, 1.0, "corridor", MEASURED_AT_MS)
            + "]";

    mockMvc
        .perform(postJson(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.received").value(4))
        .andExpect(jsonPath("$.published").value(1))
        .andExpect(jsonPath("$.results[0].outcome").value("PUBLISHED"))
        .andExpect(jsonPath("$.results[1].targetId").value("no-such-tag"))
        .andExpect(jsonPath("$.results[1].outcome").value("DROPPED_UNKNOWN_DEVICE"))
        .andExpect(jsonPath("$.results[2].outcome").value("DROPPED_NOT_PATIENT_TAG"))
        .andExpect(jsonPath("$.results[3].outcome").value("DROPPED_OUT_OF_ORDER"));
  }

  @Test
  void aMalformedItemRejectsTheWholeRequestWithoutIngestingAnything() throws Exception {
    String code = newTag("ward-3").getCode();
    String unknownWithCoordinates =
        """
        {"target_id": "%s", "target_kind": "patient_tag", "x_m": 3.12, "y_m": 1.80,
         "zone_id": null, "state": "unknown", "measured_at_ms": %d}
        """
            .formatted(code, MEASURED_AT_MS);
    String body =
        "["
            + position(code, "patient_tag", 1.0, 1.0, "corridor", MEASURED_AT_MS)
            + ","
            + unknownWithCoordinates
            + "]";

    mockMvc
        .perform(postJson(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details").value(containsString("[1]")));
    assertThat(livePositions.lastOf(code)).as("앞의 멀쩡한 건도 넣지 않는다").isEmpty();
  }

  @Test
  void bodiesThatAreNotAPositionAreRejected() throws Exception {
    String badState =
        """
        {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1, "y_m": 1,
         "zone_id": "corridor", "state": "bogus", "measured_at_ms": 1730000000123}
        """;
    String missingTarget =
        """
        {"target_kind": "patient_tag", "x_m": 1, "y_m": 1, "zone_id": "corridor",
         "state": "valid", "measured_at_ms": 1730000000123}
        """;
    for (String body : new String[] {badState, missingTarget, "[]", "123", "\"x\"", "[1]"}) {
      mockMvc
          .perform(postJson(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }
    mockMvc.perform(postJson("not json")).andExpect(status().isBadRequest());
  }

  @Test
  void validationMessageListsEveryViolationInAFixedOrder() throws Exception {
    // target_id 누락 + unknown 인데 좌표 있음: 위반 2개. Set 순서와 무관하게 속성 경로 순으로 전부 붙는다
    String body =
        """
        {"target_kind": "patient_tag", "x_m": 1, "y_m": 1, "zone_id": null,
         "state": "unknown", "measured_at_ms": 1730000000123}
        """;
    for (int i = 0; i < 3; i++) {
      mockMvc
          .perform(postJson(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.details").value(startsWith("coordinatesConsistentWithState: ")))
          .andExpect(jsonPath("$.details").value(containsString("; targetId: ")));
    }
  }

  @Test
  void arraysLargerThanTheLimitAreRejected() throws Exception {
    String item = position("patient-tag-01", "patient_tag", 1.0, 1.0, "corridor", MEASURED_AT_MS);
    String body =
        "["
            + String.join(",", Collections.nCopies(DevPositionController.MAX_ITEMS + 1, item))
            + "]";

    mockMvc
        .perform(postJson(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details").value(containsString("1000")));
  }

  private Device newTag(String wardCode) {
    return deviceService.register(
        new DeviceRegisterRequest(
            "dev-" + UUID.randomUUID().toString().substring(0, 8),
            Device.PATIENT_TAG,
            "stella",
            null,
            wardCode,
            null));
  }

  private static String position(
      String targetId, String kind, double x, double y, String zone, long measuredAtMs) {
    return """
        {"target_id": "%s", "target_kind": "%s", "x_m": %s, "y_m": %s, "zone_id": "%s",
         "state": "valid", "measured_at_ms": %d, "age_ms": 150, "config_version": "sim-layout-01"}
        """
        .formatted(targetId, kind, x, y, zone, measuredAtMs);
  }

  private static MockHttpServletRequestBuilder postJson(String body) {
    return post(PATH)
        .contentType(MediaType.APPLICATION_JSON)
        .header(ConfiguredServiceKeyAuthenticator.SERVICE_KEY_HEADER, REPLAY_KEY)
        .content(body);
  }
}
