package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.model.Source;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 개발용 경보 생성 API. 재생 도구 키로만 호출 가능, 출처 REPLAY 로 저장 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DevAlertApiTest {

  private static final String PATH = "/api/internal/dev/alerts";
  private static final String REPLAY_KEY = "test-replay-service-key";

  @Autowired private WebApplicationContext context;
  @Autowired private AlertRepository alertRepository;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void replayToolCreatesAnAlert() throws Exception {
    String body =
        mockMvc
            .perform(
                post(PATH)
                    .header("X-Service-Key", REPLAY_KEY)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"type": "FALL", "wardCode": "ward-3", "emrPatientId": "P-0003",
                         "roomName": "305호", "bedNo": 3, "payload": {"score": 0.9}}
                        """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.duplicated").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString();

    UUID alertId = UUID.fromString(JsonPath.read(body, "$.alertId"));
    Alert alert = alertRepository.findById(alertId).orElseThrow();
    assertThat(alert.getSource()).isEqualTo(Source.REPLAY);
    assertThat(alert.getEventId()).startsWith("dev-");
    assertThat(alert.getOccurredAt()).isNotNull();
  }

  @Test
  void missingWardCodeIsRejected() throws Exception {
    mockMvc
        .perform(
            post(PATH)
                .header("X-Service-Key", REPLAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\": \"FALL\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void callingWithoutAServiceKeyIsUnauthorized() throws Exception {
    mockMvc
        .perform(
            post(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\": \"FALL\", \"wardCode\": \"ward-3\"}"))
        .andExpect(status().isUnauthorized());
  }
}
