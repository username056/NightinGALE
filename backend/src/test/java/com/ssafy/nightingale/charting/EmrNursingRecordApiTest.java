package com.ssafy.nightingale.charting;

import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrSavedNursingRecord;
import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 환자 EMR 간호기록 목록(GET /api/patients/{id}/nursing-records). EMR 기록에 양식 표시 이름·작성자 이름을 붙이고, 모르는 환자는
 * 404, EMR 이 죽으면 503. Mock EMR 은 가짜로 바꾼다.
 *
 * <p>환자·직원 명단 캐시는 컨텍스트를 같이 쓰는 테스트끼리 남으므로, 이 테스트만 쓰는 병동과 테스트마다 다른 환자 ID 를 쓴다.
 */
class EmrNursingRecordApiTest extends AbstractIntegrationTest {

  private static final String WARD = "ward-emr-records-test";

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    given(emrStaffClient.listByWard(WARD))
        .willReturn(
            List.of(
                new EmrStaff("N-001", "간호사 A", "NURSE", WARD),
                new EmrStaff("N-002", "간호사 B", "NURSE", WARD)));
  }

  @Test
  void returnsEmrRecordsWithTemplateLabelsAndAuthorNames() throws Exception {
    EmrPatient patient = admitted("P-REC-0001");
    given(emrNursingRecordReader.listByPatient(patient.emrPatientId()))
        .willReturn(
            Optional.of(
                List.of(
                    record(
                        "EMR-REC-1017",
                        "FALL_FOLLOWUP",
                        "N-002",
                        "NIGHTINGALE",
                        "2026-11-12T12:44:00Z",
                        new EmrSavedNursingRecord.Field("focus", "낙상"),
                        new EmrSavedNursingRecord.Field("data", "침상 옆 바닥에 앉아 있음"),
                        new EmrSavedNursingRecord.Field("action", ""),
                        new EmrSavedNursingRecord.Field("response", "")),
                    record(
                        "EMR-REC-1003",
                        "ROUNDING",
                        "N-009",
                        "EMR",
                        "2026-11-10T17:10:00Z",
                        new EmrSavedNursingRecord.Field("focus", "수면 장애")))));

    mockMvc
        .perform(get(path(patient)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].recordId", contains("EMR-REC-1017", "EMR-REC-1003")))
        .andExpect(jsonPath("$[0].templateType").value("FALL_FOLLOWUP"))
        .andExpect(jsonPath("$[0].templateName").value("낙상 후속 기록"))
        .andExpect(jsonPath("$[0].recordedAt").value("2026-11-12T12:44:00Z"))
        .andExpect(jsonPath("$[0].authorStaffId").value("N-002"))
        .andExpect(jsonPath("$[0].authorName").value("간호사 B"))
        .andExpect(jsonPath("$[0].source").value("NIGHTINGALE"))
        .andExpect(
            jsonPath("$[0].fields[*].fieldKey", contains("focus", "data", "action", "response")))
        .andExpect(
            jsonPath(
                "$[0].fields[*].label",
                contains("Focus", "D (Data)", "A (Action)", "R (Response)")))
        .andExpect(jsonPath("$[0].fields[1].value").value("침상 옆 바닥에 앉아 있음"))
        .andExpect(jsonPath("$[1].templateName").value("라운딩"))
        .andExpect(jsonPath("$[1].source").value("EMR"))
        // 병동 직원 명단에 없는 작성자는 이름 없이 ID 만
        .andExpect(jsonPath("$[1].authorStaffId").value("N-009"))
        .andExpect(jsonPath("$[1].authorName").doesNotExist());
  }

  @Test
  void patientWithoutRecordsIsEmptyList() throws Exception {
    EmrPatient patient = admitted("P-REC-0002");
    given(emrNursingRecordReader.listByPatient(patient.emrPatientId()))
        .willReturn(Optional.of(List.of()));

    mockMvc
        .perform(get(path(patient)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  /** EMR 이 우리 양식이 아닌 기록을 줘도 버리지 않는다. 양식 이름은 없고 칸 이름은 키 그대로 */
  @Test
  void recordOfUnknownTemplateKeepsKeysAsLabels() throws Exception {
    EmrPatient patient = admitted("P-REC-0003");
    given(emrNursingRecordReader.listByPatient(patient.emrPatientId()))
        .willReturn(
            Optional.of(
                List.of(
                    record(
                        "EMR-REC-2001",
                        "SOAP",
                        "N-001",
                        "EMR",
                        "2026-11-11T01:00:00Z",
                        new EmrSavedNursingRecord.Field("subjective", "어지럽다고 함")))));

    mockMvc
        .perform(get(path(patient)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].templateType").value("SOAP"))
        .andExpect(jsonPath("$[0].templateName").doesNotExist())
        .andExpect(jsonPath("$[0].fields[0].fieldKey").value("subjective"))
        .andExpect(jsonPath("$[0].fields[0].label").value("subjective"))
        .andExpect(jsonPath("$[0].authorName").value("간호사 A"));
  }

  @Test
  void unknownPatientIs404WithoutReadingRecords() throws Exception {
    given(emrPatientClient.find("P-REC-NONE")).willReturn(Optional.empty());

    mockMvc
        .perform(get("/api/patients/P-REC-NONE/nursing-records"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
    verify(emrNursingRecordReader, never()).listByPatient(anyString());
  }

  /** 명단에는 있지만 EMR 간호기록 쪽이 모르는 환자 */
  @Test
  void patientUnknownToEmrRecordsIs404() throws Exception {
    EmrPatient patient = admitted("P-REC-0004");
    given(emrNursingRecordReader.listByPatient(patient.emrPatientId()))
        .willReturn(Optional.empty());

    mockMvc
        .perform(get(path(patient)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
  }

  @Test
  void emrDownIs503() throws Exception {
    EmrPatient patient = admitted("P-REC-0005");
    given(emrNursingRecordReader.listByPatient(patient.emrPatientId()))
        .willThrow(new EmrUnavailableException());

    mockMvc
        .perform(get(path(patient)))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  /** EMR 명단에서 환자를 찾을 수 있게 한다. 처음이면 병동 명단도 읽으므로 같이 준다 */
  private EmrPatient admitted(String emrPatientId) {
    EmrPatient patient =
        new EmrPatient(
            emrPatientId,
            WARD,
            "김영자",
            LocalDate.parse("1938-05-14"),
            "F",
            "221호",
            2,
            true,
            "알츠하이머 치매",
            LocalDate.parse("2026-09-15"),
            EmrPatientStatus.ADMITTED,
            Instant.parse("2026-10-28T00:00:00Z"));
    given(emrPatientClient.find(emrPatientId)).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted(WARD)).willReturn(List.of(patient));
    return patient;
  }

  private static EmrSavedNursingRecord record(
      String recordId,
      String templateType,
      String authorStaffId,
      String source,
      String recordedAt,
      EmrSavedNursingRecord.Field... fields) {
    return new EmrSavedNursingRecord(
        recordId,
        templateType,
        List.of(fields),
        authorStaffId,
        Instant.parse(recordedAt),
        Instant.parse(recordedAt),
        source);
  }

  private static String path(EmrPatient patient) {
    return "/api/patients/" + patient.emrPatientId() + "/nursing-records";
  }
}
