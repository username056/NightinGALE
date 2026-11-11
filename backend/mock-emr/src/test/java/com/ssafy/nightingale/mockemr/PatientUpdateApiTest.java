package com.ssafy.nightingale.mockemr;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 환자 수정(MEMR-04). DB 의 명단을 바꾸므로 테스트마다 컨텍스트(새 메모리 DB)를 띄운다(다른 테스트가 시드 그대로를 기대한다). */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PatientUpdateApiTest {

  private static final String SEED_UPDATED_AT = "2026-10-28T00:00:00Z";

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void changesOnlySentFieldsAndUpdatedAt() throws Exception {
    mockMvc
        .perform(patch("P-0001", "{\"bedNo\":3}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.bedNo").value(3))
        .andExpect(jsonPath("$.roomName").value("305호"))
        .andExpect(jsonPath("$.fallHighRisk").value(true))
        .andExpect(jsonPath("$.status").value("ADMITTED"))
        .andExpect(jsonPath("$.updatedAt").value(not(SEED_UPDATED_AT)));

    mockMvc.perform(get("/api/patients/P-0001")).andExpect(jsonPath("$.bedNo").value(3));
  }

  @Test
  void movesRoomAndChangesFallRisk() throws Exception {
    mockMvc
        .perform(patch("P-0003", "{\"roomName\":\" 306호 \",\"fallHighRisk\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roomName").value("306호"))
        .andExpect(jsonPath("$.bedNo").value(1))
        .andExpect(jsonPath("$.fallHighRisk").value(true));
  }

  @Test
  void dischargedPatientLeavesWardList() throws Exception {
    mockMvc
        .perform(patch("P-0004", "{\"status\":\"DISCHARGED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISCHARGED"));

    mockMvc
        .perform(get("/api/patients").param("wardId", "ward-3"))
        .andExpect(jsonPath("$", hasSize(3)))
        .andExpect(jsonPath("$[*].emrPatientId", not(hasItem("P-0004"))));
  }

  @Test
  void sameValuesKeepUpdatedAt() throws Exception {
    mockMvc
        .perform(patch("P-0003", "{\"roomName\":\"303호\",\"bedNo\":1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updatedAt").value(SEED_UPDATED_AT));
  }

  @Test
  void emptyPatchIs400() throws Exception {
    mockMvc
        .perform(patch("P-0003", "{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("바꿀 항목을 하나 이상 보내세요."));
  }

  // 모르는 필드는 무시되므로 오타 난 요청이 아무것도 안 바꾸고 성공한 것처럼 보이지 않게 막는다
  @Test
  void misspelledFieldOnlyIs400() throws Exception {
    mockMvc
        .perform(patch("P-0003", "{\"bed\":2}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void invalidValuesAre400() throws Exception {
    mockMvc
        .perform(patch("P-0003", "{\"roomName\":\" \",\"bedNo\":0}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("bedNo 는 1 이상이어야 합니다. roomName 을 입력하세요."));
  }

  @Test
  void unknownPatientIs404() throws Exception {
    mockMvc
        .perform(patch("P-0099", "{\"bedNo\":1}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("환자를 찾을 수 없습니다: P-0099"));
  }

  private static RequestBuilder patch(String emrPatientId, String body) {
    return MockMvcRequestBuilders.patch("/api/patients/" + emrPatientId)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }
}
