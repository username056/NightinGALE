package com.ssafy.nightingale.mockemr;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 1차 API(MEMR-01·02·03·07)를 기본 시드로 확인한다. */
@SpringBootTest
class MockEmrApiTest {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void verifyReturnsStaffWithoutPassword() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":\"nurse01\",\"password\":\"demo1234\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.staffId").value("N-001"))
        .andExpect(jsonPath("$.name").value("간호사 A"))
        .andExpect(jsonPath("$.role").value("NURSE"))
        .andExpect(jsonPath("$.wardId").value("ward-3"))
        .andExpect(jsonPath("$.password").doesNotExist())
        .andExpect(jsonPath("$.loginId").doesNotExist());
  }

  @Test
  void verifyRejectsWrongPassword() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":\"nurse01\",\"password\":\"wrong\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
  }

  @Test
  void verifyRejectsUnknownLoginId() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":\"nobody\",\"password\":\"demo1234\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
  }

  @Test
  void verifyRejectsBlankValues() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":\"\",\"password\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("loginId 를 입력하세요. password 를 입력하세요."));
  }

  @Test
  void verifyRejectsMissingPassword() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":\"nurse01\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("password 를 입력하세요."));
  }

  @Test
  void verifyRejectsMissingBody() throws Exception {
    mockMvc
        .perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("요청 본문이 비었거나 JSON 형식이 아닙니다."));
  }

  @Test
  void verifyRejectsBrokenJson() throws Exception {
    mockMvc
        .perform(verify("{\"loginId\":"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("요청 본문이 비었거나 JSON 형식이 아닙니다."));
  }

  @Test
  void listReturnsAdmittedPatientsOfWardSortedByRoomAndBed() throws Exception {
    mockMvc
        .perform(get("/api/patients").param("wardId", "ward-3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(4)))
        .andExpect(jsonPath("$[*].emrPatientId", contains("P-0002", "P-0001", "P-0003", "P-0004")))
        .andExpect(jsonPath("$[0].roomName").value("221호"))
        .andExpect(jsonPath("$[0].bedNo").value(1))
        .andExpect(jsonPath("$[0].wardId").value("ward-3"));
  }

  @Test
  void listWritesDatesAsIsoStrings() throws Exception {
    mockMvc
        .perform(get("/api/patients").param("wardId", "ward-3"))
        .andExpect(jsonPath("$[0].birthDate").value("1944-11-02"))
        .andExpect(jsonPath("$[0].admittedAt").value("2026-08-20"))
        .andExpect(jsonPath("$[0].updatedAt").value("2026-10-28T00:00:00Z"))
        .andExpect(jsonPath("$[0].status").value("ADMITTED"));
  }

  @Test
  void listOfUnknownWardIsEmpty() throws Exception {
    mockMvc
        .perform(get("/api/patients").param("wardId", "ward-9"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  void staffListReturnsWardStaffWithoutCredentials() throws Exception {
    mockMvc
        .perform(get("/api/staff").param("wardId", "ward-3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].staffId", contains("N-001", "N-002", "N-003")))
        .andExpect(jsonPath("$[0].name").value("간호사 A"))
        .andExpect(jsonPath("$[2].role").value("HEAD_NURSE"))
        .andExpect(jsonPath("$[0].password").doesNotExist())
        .andExpect(jsonPath("$[0].loginId").doesNotExist());
  }

  @Test
  void staffListOfUnknownWardIsEmptyAndWardIdIsRequired() throws Exception {
    mockMvc
        .perform(get("/api/staff").param("wardId", "ward-9"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
    mockMvc.perform(get("/api/staff")).andExpect(status().isBadRequest());
  }

  @Test
  void listRequiresWardId() throws Exception {
    mockMvc
        .perform(get("/api/patients"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("wardId 파라미터가 필요합니다."));
  }

  @Test
  void listRejectsBlankWardId() throws Exception {
    mockMvc
        .perform(get("/api/patients").param("wardId", ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("wardId 를 입력하세요."));
  }

  @Test
  void getReturnsOnePatient() throws Exception {
    mockMvc
        .perform(get("/api/patients/P-0003"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.emrPatientId").value("P-0003"))
        .andExpect(jsonPath("$.name").value("이OO"))
        .andExpect(jsonPath("$.fallHighRisk").value(false))
        .andExpect(jsonPath("$.diagnosis").value("혈관성 치매"));
  }

  @Test
  void getReturnsDischargedPatientToo() throws Exception {
    mockMvc
        .perform(get("/api/patients/P-0005"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISCHARGED"));
  }

  @Test
  void getUnknownPatientIs404() throws Exception {
    mockMvc
        .perform(get("/api/patients/P-0099"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("환자를 찾을 수 없습니다: P-0099"))
        .andExpect(jsonPath("$.instance").value("/api/patients/P-0099"));
  }

  @Test
  void healthIsUp() throws Exception {
    mockMvc
        .perform(get("/health"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"status\":\"UP\"}", JsonCompareMode.STRICT));
  }

  @Test
  void openApiDocsAreServed() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.info.title").value("Mock EMR API"));
  }

  private static RequestBuilder verify(String body) {
    return post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON).content(body);
  }
}
