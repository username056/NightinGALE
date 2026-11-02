package com.ssafy.nightingale.device;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 장치 등록·조회와 병동 장치 목록(API-08). 기본 환자 태그(patient-tag-01~03, ward-3)는 V4 마이그레이션이 넣는다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DeviceApiTest {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void registeredDeviceCanBeReadBack() throws Exception {
    String code = newCode();
    register(
            """
            {"deviceId": "%s", "kind": "patient_tag", "board": "stella", "wardId": "ward-2"}
            """
                .formatted(code))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.deviceId").value(code))
        .andExpect(jsonPath("$.kind").value("patient_tag"))
        .andExpect(jsonPath("$.wardId").value("ward-2"))
        .andExpect(jsonPath("$.online").value(false))
        .andExpect(jsonPath("$.lastSeenAt").doesNotExist());

    mockMvc
        .perform(get("/api/devices/" + code))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.board").value("stella"))
        .andExpect(jsonPath("$.wardId").value("ward-2"))
        .andExpect(jsonPath("$.emrPatientId").doesNotExist());

    mockMvc
        .perform(get("/api/wards/ward-2/devices"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].deviceId", hasItem(code)));
  }

  @Test
  void sameDeviceIdCannotBeRegisteredTwice() throws Exception {
    String body = "{\"deviceId\": \"%s\", \"kind\": \"anchor\"}".formatted(newCode());
    register(body).andExpect(status().isCreated());
    register(body)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DEVICE_DUPLICATED"));
  }

  @Test
  void unknownWardIsRejected() throws Exception {
    register(
            "{\"deviceId\": \"%s\", \"kind\": \"anchor\", \"wardId\": \"ward-9\"}"
                .formatted(newCode()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
    mockMvc
        .perform(get("/api/wards/ward-9/devices"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  @Test
  void unknownKindIsRejected() throws Exception {
    register("{\"deviceId\": \"%s\", \"kind\": \"PHONE\"}".formatted(newCode()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void unknownDeviceIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/devices/no-such-device"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
  }

  @Test
  void wardListCanBeFilteredByKind() throws Exception {
    mockMvc
        .perform(get("/api/wards/ward-3/devices").param("kind", "patient_tag"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].deviceId", hasItem("patient-tag-01")));
    mockMvc
        .perform(get("/api/wards/ward-3/devices").param("kind", "anchor"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].deviceId", not(hasItem("patient-tag-01"))));
  }

  private ResultActions register(String body) throws Exception {
    return mockMvc.perform(
        post("/api/devices").contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static String newCode() {
    return "test-" + UUID.randomUUID().toString().substring(0, 8);
  }
}
