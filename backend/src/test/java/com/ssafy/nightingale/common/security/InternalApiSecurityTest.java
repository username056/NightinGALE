package com.ssafy.nightingale.common.security;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 실제 SecurityFilterChain 을 거쳐 서비스 키 체인({@code /api/internal/**})의 인증·인가 결과를 확인한다. test 프로파일은
 * permit-all=true 라서, 사용자 체인이 열려 있어도 내부 API 는 키를 검사하는지도 함께 확인된다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class InternalApiSecurityTest {

  private static final String DEV_POSITIONS = "/api/internal/dev/wards/ward-1/positions";
  private static final String REPLAY_KEY = "test-replay-service-key";
  private static final String FALL_AI_KEY = "test-fall-ai-service-key";

  private static final String VALID_POSITION =
      """
      {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 3.12, "y_m": 1.80,
       "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123}
      """;

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void replayServiceCanPublishPositions() throws Exception {
    mockMvc
        .perform(postJson(DEV_POSITIONS, REPLAY_KEY, VALID_POSITION))
        .andExpect(status().isNoContent());
  }

  @Test
  void anotherServiceIsForbiddenFromDevApi() throws Exception {
    mockMvc
        .perform(postJson(DEV_POSITIONS, FALL_AI_KEY, VALID_POSITION))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));
  }

  @Test
  void missingKeyIsUnauthorizedEvenWhenPermitAllIsOn() throws Exception {
    mockMvc
        .perform(postJson(DEV_POSITIONS, null, VALID_POSITION))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("SERVICE_KEY_INVALID"));
  }

  @Test
  void internalPathWithoutRuleIsForbidden() throws Exception {
    mockMvc
        .perform(postJson("/api/internal/unregistered", REPLAY_KEY, "{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));
  }

  @Test
  void unknownStateWithCoordinatesIsRejected() throws Exception {
    String body =
        """
        {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 3.12, "y_m": 1.80,
         "zone_id": null, "state": "unknown", "measured_at_ms": 1730000000123}
        """;

    mockMvc.perform(postJson(DEV_POSITIONS, REPLAY_KEY, body)).andExpect(status().isBadRequest());
  }

  @Test
  void unknownStateWithZoneIsRejected() throws Exception {
    String body =
        """
        {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": null, "y_m": null,
         "zone_id": "room-101", "state": "unknown", "measured_at_ms": 1730000000123}
        """;

    mockMvc.perform(postJson(DEV_POSITIONS, REPLAY_KEY, body)).andExpect(status().isBadRequest());
  }

  private static MockHttpServletRequestBuilder postJson(String path, String key, String body) {
    MockHttpServletRequestBuilder request =
        post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    return key == null
        ? request
        : request.header(ConfiguredServiceKeyAuthenticator.SERVICE_KEY_HEADER, key);
  }
}
