package com.ssafy.nightingale.ward;

import static org.hamcrest.Matchers.contains;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 병동 환자 목록(API-06, POS-06). 스냅샷의 patients 와 같은 변환을 쓰므로 병실 구역·침상 표시·태그가 같은 규칙으로 나오는지와, 스냅샷과 다른 EMR
 * 장애 응답(503)을 본다.
 */
class WardPatientsApiTest extends AbstractIntegrationTest {

  /** 입원실 하나(roomName 301호)와 복도. %s 는 configVersion */
  private static final String LAYOUT =
      """
      {
        "configVersion": "%s",
        "bounds": [0.0, 0.0, 10.0, 6.0],
        "zones": [
          {"id": "room-1", "kind": "room", "label": "301호", "roomName": "301호",
           "polygon": [[0, 2], [5, 2], [5, 6], [0, 6]]},
          {"id": "hall", "kind": "corridor", "label": "복도", "polygon": [[0, 0], [10, 0], [10, 2], [0, 2]]}
        ]
      }
      """;

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private EmrPatientService emrPatientService;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String ward;
  private String pa;
  private String pb;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    ward = "test-" + UUID.randomUUID().toString().substring(0, 8);
    pa = "P-" + UUID.randomUUID().toString().substring(0, 8);
    pb = "P-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, '환자 목록 병동')", ward);
  }

  /** EMR 명단 순서 그대로, 병실 이름이 배치의 roomName 과 같으면 그 구역, 지금 단 태그가 있으면 tagId */
  @Test
  void listsPatientsInWebCardShape() throws Exception {
    mockMvc
        .perform(
            put("/api/wards/" + ward + "/layout")
                .header("Authorization", token("HEAD_NURSE", ward))
                .contentType(MediaType.APPLICATION_JSON)
                .content(LAYOUT.formatted("lab-test-" + UUID.randomUUID())))
        .andExpect(status().isOk());
    given(emrPatientClient.listAdmitted(ward))
        .willReturn(List.of(patient(pa, "301호", 2, true), patient(pb, "302호", 1, false)));
    String tag = "tag-" + UUID.randomUUID().toString().substring(0, 8);
    mockMvc
        .perform(
            post("/api/devices")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"deviceId\": \"%s\", \"kind\": \"patient_tag\", \"wardId\": \"%s\"}"
                        .formatted(tag, ward)))
        .andExpect(status().isCreated());
    patientLinkService.link(tag, pa);

    mockMvc
        .perform(patients(ward))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].emrPatientId", contains(pa, pb)))
        .andExpect(jsonPath("$[0].name").value("환자 " + pa))
        .andExpect(jsonPath("$[0].zoneId").value("room-1"))
        .andExpect(jsonPath("$[0].roomLabel").value("301호"))
        .andExpect(jsonPath("$[0].bedLabel").value("2번 침상"))
        .andExpect(jsonPath("$[0].fallHighRisk").value(true))
        .andExpect(jsonPath("$[0].tagId").value(tag))
        .andExpect(jsonPath("$[1].zoneId").doesNotExist())
        .andExpect(jsonPath("$[1].fallHighRisk").value(false))
        .andExpect(jsonPath("$[1].tagId").doesNotExist());
  }

  /** 배치가 없는 병동도 목록은 나온다. 구역만 비운다 */
  @Test
  void answersWithoutLayout() throws Exception {
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient(pa, "301호", 1, false)));

    mockMvc
        .perform(patients(ward))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].emrPatientId").value(pa))
        .andExpect(jsonPath("$[0].zoneId").doesNotExist())
        .andExpect(jsonPath("$[0].roomLabel").value("301호"));
  }

  /** 읽은 적 있으면 EMR 이 죽어도 마지막 명단으로 200, 한 번도 못 읽었으면 503. 스냅샷(빈 목록 200)과 다른 점 */
  @Test
  void emrOutageAnswersWithLastRosterOr503() throws Exception {
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient(pa, "301호", 1, false)));
    emrPatientService.refresh(ward, Instant.now());
    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());
    emrPatientService.refresh(ward, Instant.now());

    mockMvc
        .perform(patients(ward))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].emrPatientId").value(pa));

    String neverLoaded = "test-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, '빈 병동')", neverLoaded);
    given(emrPatientClient.listAdmitted(neverLoaded)).willThrow(new EmrUnavailableException());
    mockMvc
        .perform(patients(neverLoaded))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  @Test
  void unknownWardIsNotFound() throws Exception {
    mockMvc
        .perform(patients("ward-9"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  /** 스냅샷과 같은 규칙: 토큰 없으면 401, 토큰 병동 밖은 403 */
  @Test
  void onlyStaffOfTheWardCanReadPatients() throws Exception {
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of());
    mockMvc
        .perform(get("/api/wards/" + ward + "/patients"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(
            get("/api/wards/" + ward + "/patients")
                .header("Authorization", token("NURSE", "ward-2")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc.perform(patients(ward)).andExpect(status().isOk());
  }

  private MockHttpServletRequestBuilder patients(String wardCode) {
    return get("/api/wards/" + wardCode + "/patients")
        .header("Authorization", token("NURSE", wardCode));
  }

  private String token(String role, String wardCode) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef("N-001", "간호사", role, wardCode, Shift.DAY), Instant.now())
            .value();
  }

  private EmrPatient patient(String id, String room, int bed, boolean fallHighRisk) {
    return new EmrPatient(
        id,
        ward,
        "환자 " + id,
        LocalDate.of(1940, 1, 1),
        "F",
        room,
        bed,
        fallHighRisk,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
