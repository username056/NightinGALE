package com.ssafy.nightingale.mockemr;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 간호기록 받기(MEMR-05)와 목록(MEMR-06). 받은 기록이 DB 에 쌓이므로 테스트마다 컨텍스트(새 메모리 DB)를 띄운다. */
@SpringBootTest(properties = "mock-emr.api-key=" + NursingRecordApiTest.KEY)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class NursingRecordApiTest {

  static final String KEY = "test-mock-emr-api-key";

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
  }

  @Test
  void savesNewRecordWith201() throws Exception {
    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.recordId").value("EMR-REC-0001"))
        .andExpect(jsonPath("$.createdAt").isNotEmpty());
  }

  @Test
  void sameExternalIdReturnsFirstRecordWith200() throws Exception {
    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")))
        .andExpect(status().isCreated());

    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0003", "2026-11-12T13:00:00Z")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recordId").value("EMR-REC-0001"));

    mockMvc
        .perform(list("P-0003"))
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].recordedAt").value("2026-11-12T12:44:00Z"));
  }

  // 같은 번호를 다른 환자 기록에 붙였으면 200 으로 넘기지 않고 알린다
  @Test
  void sameExternalIdForOtherPatientIs409() throws Exception {
    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")))
        .andExpect(status().isCreated());

    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0001", "2026-11-12T12:44:00Z")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EXTERNAL_ID_CONFLICT"));

    mockMvc.perform(list("P-0001")).andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  void listIsNewestFirstAndKeepsFieldOrder() throws Exception {
    mockMvc.perform(save(KEY, record("DRAFT-1", "P-0003", "2026-11-12T12:00:00Z")));
    mockMvc.perform(save(KEY, record("DRAFT-2", "P-0003", "2026-11-12T13:00:00Z")));

    mockMvc
        .perform(list("P-0003"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].recordId", contains("EMR-REC-0002", "EMR-REC-0001")))
        .andExpect(jsonPath("$[0].fields[*].key", contains("focus", "data", "action", "response")))
        .andExpect(jsonPath("$[0].fields[0].value").value("낙상"))
        .andExpect(jsonPath("$[0].templateType").value("FALL_FOLLOWUP"))
        .andExpect(jsonPath("$[0].authorStaffId").value("N-002"))
        .andExpect(jsonPath("$[0].source").value("NIGHTINGALE"));
  }

  @Test
  void listOfPatientWithoutRecordsIsEmpty() throws Exception {
    mockMvc.perform(list("P-0001")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  void missingKeyIs401() throws Exception {
    mockMvc
        .perform(save(null, record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("API_KEY_INVALID"))
        .andExpect(jsonPath("$.detail").value("X-API-KEY 가 없거나 틀렸습니다."));
  }

  @Test
  void wrongKeyIs401() throws Exception {
    mockMvc
        .perform(save("wrong-key", record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("API_KEY_INVALID"));
  }

  // 키 없는 요청에는 본문 검증 결과를 알려 주지 않는다
  @Test
  void keyIsCheckedBeforeBody() throws Exception {
    mockMvc
        .perform(save(null, "{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("API_KEY_INVALID"));
  }

  @Test
  void unknownPatientIs404() throws Exception {
    mockMvc
        .perform(save(KEY, record("DRAFT-1", "P-0099", "2026-11-12T12:44:00Z")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
  }

  @Test
  void blankExternalIdAndEmptyFieldsAre400() throws Exception {
    String body =
        """
        {"externalId":"","emrPatientId":"P-0003","authorStaffId":"N-002",
         "recordedAt":"2026-11-12T12:44:00Z","templateType":"ROUNDING","fields":[],
         "source":"NIGHTINGALE"}
        """;
    mockMvc
        .perform(save(KEY, body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.detail").value("externalId 를 입력하세요. fields 를 하나 이상 보내세요."));
  }

  @Test
  void blankFieldKeyIs400() throws Exception {
    String body =
        """
        {"externalId":"DRAFT-1","emrPatientId":"P-0003","authorStaffId":"N-002",
         "recordedAt":"2026-11-12T12:44:00Z","templateType":"ROUNDING",
         "fields":[{"key":"","value":"x"}],"source":"NIGHTINGALE"}
        """;
    mockMvc
        .perform(save(KEY, body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("fields 의 key 를 입력하세요."));
  }

  @Test
  void unknownTemplateTypeIs400() throws Exception {
    mockMvc
        .perform(
            save(
                KEY,
                record("DRAFT-1", "P-0003", "2026-11-12T12:44:00Z")
                    .replace("FALL_FOLLOWUP", "OTHER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void listRequiresPatientId() throws Exception {
    mockMvc
        .perform(get("/emr/nursing-records"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("emrPatientId 파라미터가 필요합니다."));
  }

  @Test
  void listOfUnknownPatientIs404() throws Exception {
    mockMvc
        .perform(list("P-0099"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
  }

  private static String record(String externalId, String emrPatientId, String recordedAt) {
    return """
        {"externalId":"%s","emrPatientId":"%s","authorStaffId":"N-002","recordedAt":"%s",
         "templateType":"FALL_FOLLOWUP",
         "fields":[{"key":"focus","value":"낙상"},{"key":"data","value":"침상 옆 바닥에 앉아 있음"},
                   {"key":"action","value":"활력징후 확인"},{"key":"response","value":"통증 호소 없음"}],
         "source":"NIGHTINGALE"}
        """
        .formatted(externalId, emrPatientId, recordedAt);
  }

  // key 가 null 이면 X-API-KEY 헤더를 붙이지 않는다
  private static RequestBuilder save(String key, String body) {
    MockHttpServletRequestBuilder request =
        post("/emr/nursing-records").contentType(MediaType.APPLICATION_JSON).content(body);
    return key == null ? request : request.header("X-API-KEY", key);
  }

  private static RequestBuilder list(String emrPatientId) {
    return get("/emr/nursing-records").param("emrPatientId", emrPatientId);
  }
}
