package com.ssafy.nightingale.mockemr;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 처음 상태로(POST /admin/reset). 받은 기록이 지워지고 환자가 시드 값으로 돌아가며, 기록 ID 도 처음부터 다시 붙는다. */
@SpringBootTest(properties = "mock-emr.api-key=" + ResetApiTest.KEY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ResetApiTest {

  static final String KEY = "test-mock-emr-api-key";

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void resetRemovesRecordsAndRestoresSeed() throws Exception {
    mockMvc.perform(save("DRAFT-1")).andExpect(status().isCreated());
    mockMvc
        .perform(
            patch("/api/patients/P-0003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bedNo\":2,\"status\":\"DISCHARGED\"}"))
        .andExpect(status().isOk());

    mockMvc.perform(post("/admin/reset")).andExpect(status().isNoContent());

    mockMvc
        .perform(get("/emr/nursing-records").param("emrPatientId", "P-0003"))
        .andExpect(jsonPath("$", hasSize(0)));
    mockMvc
        .perform(get("/api/patients/P-0003"))
        .andExpect(jsonPath("$.bedNo").value(1))
        .andExpect(jsonPath("$.status").value("ADMITTED"))
        .andExpect(jsonPath("$.updatedAt").value("2026-10-28T00:00:00Z"));
  }

  @Test
  void recordIdStartsOverAfterReset() throws Exception {
    mockMvc.perform(save("DRAFT-1")).andExpect(jsonPath("$.recordId").value("EMR-REC-0001"));
    mockMvc.perform(save("DRAFT-2")).andExpect(jsonPath("$.recordId").value("EMR-REC-0002"));

    mockMvc.perform(post("/admin/reset")).andExpect(status().isNoContent());

    // 지운 기록의 externalId 도 처음 받는 것으로 본다
    mockMvc
        .perform(save("DRAFT-2"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.recordId").value("EMR-REC-0001"));
  }

  private static RequestBuilder save(String externalId) {
    return post("/emr/nursing-records")
        .header("X-API-KEY", KEY)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"externalId":"%s","emrPatientId":"P-0003","authorStaffId":"N-002",
             "recordedAt":"2026-11-12T12:44:00Z","templateType":"FALL_FOLLOWUP",
             "fields":[{"key":"focus","value":"낙상"}],"source":"NIGHTINGALE"}
            """
                .formatted(externalId));
  }
}
