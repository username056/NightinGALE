package com.ssafy.nightingale.charting;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * S15P31C101-595: 초안 찾기 조회
 *
 * <ul>
 *   <li>Capture 기준 draftId 조회(생성 전 null, 생성 후 ID, 없는 Capture 404)
 *   <li>환자·날짜 기준 목록(현재 지정 환자, Asia/Seoul 날짜, 전송 전 상태, 발화·근거 미포함)
 *   <li>permit-all 체인 역할 검사. 운영 체인은 {@link CaptureProductionSecurityTest}
 * </ul>
 */
class DraftQueryApiTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T595-";
  private static final String PATIENT_PREFIX = "P595-";

  /** Asia/Seoul 2026-11-05 00:00 */
  private static final Instant SEOUL_DAY_START = Instant.parse("2026-11-04T15:00:00Z");

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String staffId;
  private String nurseToken;
  private String patientId;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    nurseToken = tokenOf("NURSE");
    patientId = PATIENT_PREFIX + UUID.randomUUID();
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE draft_id IN "
            + "(SELECT d.id FROM draft d JOIN capture c ON c.id=d.capture_id WHERE c.staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM utterance WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
  }

  // ---- GET /api/captures/{captureId}/draft ----

  @Test
  void captureDraftIsNullBeforeGeneration() throws Exception {
    UUID captureId = insertCapture(SEOUL_DAY_START.plusSeconds(3600));

    getAsNurse("/api/captures/" + captureId + "/draft")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.captureId").value(captureId.toString()))
        .andExpect(jsonPath("$.draftId").value((Object) null));
  }

  @Test
  void captureDraftReturnsDraftIdAfterGeneration() throws Exception {
    UUID captureId = insertCapture(SEOUL_DAY_START.plusSeconds(3600));
    UUID draftId = insertMatchedDraft(captureId, "DRAFT", patientId);

    getAsNurse("/api/captures/" + captureId + "/draft")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").value(draftId.toString()));
  }

  @Test
  void reviewRequiredDraftIsFoundByCapture() throws Exception {
    UUID captureId = insertCapture(SEOUL_DAY_START.plusSeconds(3600));
    UUID draftId = insertReviewRequiredDraft(captureId);

    getAsNurse("/api/captures/" + captureId + "/draft")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").value(draftId.toString()));
  }

  @Test
  void unknownCaptureIs404() throws Exception {
    getAsNurse("/api/captures/" + UUID.randomUUID() + "/draft")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_CAPTURE_NOT_FOUND"));
  }

  // ---- GET /api/drafts?emrPatientId=&date= ----

  @Test
  void patientListUsesSeoulDateBoundaryAndLatestFirst() throws Exception {
    // Seoul 11-04 23:59:59 → 제외
    insertMatchedDraft(insertCapture(SEOUL_DAY_START.minusSeconds(1)), "DRAFT", patientId);
    // Seoul 11-05 00:00:00 → 포함(시작 포함)
    UUID first = insertMatchedDraft(insertCapture(SEOUL_DAY_START), "DRAFT", patientId);
    // Seoul 11-05 23:59:59 → 포함
    UUID last =
        insertMatchedDraft(insertCapture(SEOUL_DAY_START.plusSeconds(86_399)), "DRAFT", patientId);
    // Seoul 11-06 00:00:00 → 제외(끝 미포함)
    insertMatchedDraft(insertCapture(SEOUL_DAY_START.plusSeconds(86_400)), "DRAFT", patientId);

    listAsNurse(patientId, "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].draftId").value(last.toString()))
        .andExpect(jsonPath("$[1].draftId").value(first.toString()));
  }

  @Test
  void patientListKeepsFiveWorkingStatusesButHidesSentCopiedAndUnassigned() throws Exception {
    Instant at = SEOUL_DAY_START.plusSeconds(3600);
    UUID draft = insertMatchedDraft(insertCapture(at), "DRAFT", patientId);
    UUID confirmed = insertMatchedDraft(insertCapture(at.plusSeconds(60)), "CONFIRMED", patientId);
    UUID sending = insertMatchedDraft(insertCapture(at.plusSeconds(120)), "SENDING", patientId);
    UUID sendFailed =
        insertMatchedDraft(insertCapture(at.plusSeconds(180)), "SEND_FAILED", patientId);
    UUID sendUnknown =
        insertMatchedDraft(insertCapture(at.plusSeconds(240)), "SEND_UNKNOWN", patientId);
    insertMatchedDraft(insertCapture(at.plusSeconds(300)), "SENT", patientId);
    insertMatchedDraft(insertCapture(at.plusSeconds(360)), "COPIED", patientId);
    insertReviewRequiredDraft(insertCapture(at.plusSeconds(420)));

    listAsNurse(patientId, "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(5))
        .andExpect(jsonPath("$[0].draftId").value(sendUnknown.toString()))
        .andExpect(jsonPath("$[0].status").value("SEND_UNKNOWN"))
        .andExpect(jsonPath("$[0].confirmedAt").exists())
        .andExpect(jsonPath("$[1].draftId").value(sendFailed.toString()))
        .andExpect(jsonPath("$[1].status").value("SEND_FAILED"))
        .andExpect(jsonPath("$[2].draftId").value(sending.toString()))
        .andExpect(jsonPath("$[2].status").value("SENDING"))
        .andExpect(jsonPath("$[3].draftId").value(confirmed.toString()))
        .andExpect(jsonPath("$[3].status").value("CONFIRMED"))
        .andExpect(jsonPath("$[4].draftId").value(draft.toString()))
        .andExpect(jsonPath("$[4].status").value("DRAFT"));
  }

  /** 실제 교정 API(PATCH /patient) 결과가 목록 쿼리와 맞물리는지 */
  @Test
  void manuallyCorrectedDraftMovesToTheNewPatient() throws Exception {
    String originalPatient = PATIENT_PREFIX + "original-" + UUID.randomUUID();
    UUID captureId = insertCapture(SEOUL_DAY_START.plusSeconds(3600));
    UUID draftId = insertMatchedDraft(captureId, "DRAFT", originalPatient);
    given(emrPatientClient.find(patientId))
        .willReturn(Optional.of(emrPatient(patientId, EmrPatientStatus.ADMITTED)));

    listAsNurse(originalPatient, "2026-11-05").andExpect(jsonPath("$.length()").value(1));

    mockMvc
        .perform(
            patch("/api/drafts/" + draftId + "/patient")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"patientId\":\"" + patientId + "\"}"))
        .andExpect(status().isOk());

    listAsNurse(patientId, "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].draftId").value(draftId.toString()))
        .andExpect(jsonPath("$[0].version").value(1));
    listAsNurse(originalPatient, "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void listItemHasFieldValuesInTemplateOrderWithoutUtterancesOrEvidence() throws Exception {
    UUID captureId = insertCapture(SEOUL_DAY_START.plusSeconds(3600));
    UUID draftId = insertMatchedDraft(captureId, "DRAFT", patientId);
    insertField(draftId, "response", "30분 후 호전");
    insertField(draftId, "focus", "오심");
    insertField(draftId, "data", "식사 후 메스꺼움 호소");

    listAsNurse(patientId, "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].captureId").value(captureId.toString()))
        .andExpect(jsonPath("$[0].version").value(0))
        .andExpect(jsonPath("$[0].templateType").value("ROUNDING"))
        .andExpect(jsonPath("$[0].fields.length()").value(4))
        .andExpect(jsonPath("$[0].fields[0].fieldKey").value("focus"))
        .andExpect(jsonPath("$[0].fields[0].value").value("오심"))
        .andExpect(jsonPath("$[0].fields[1].fieldKey").value("data"))
        .andExpect(jsonPath("$[0].fields[2].fieldKey").value("action"))
        .andExpect(jsonPath("$[0].fields[2].value").value((Object) null))
        .andExpect(jsonPath("$[0].fields[3].value").value("30분 후 호전"))
        .andExpect(jsonPath("$[0].utterances").doesNotExist())
        .andExpect(jsonPath("$[0].fields[0].evidence").doesNotExist())
        .andExpect(jsonPath("$[0].audio").doesNotExist());
  }

  @Test
  void unknownPatientReturnsEmptyList() throws Exception {
    listAsNurse(PATIENT_PREFIX + "none-" + UUID.randomUUID(), "2026-11-05")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void invalidListQueryIs400() throws Exception {
    listAsNurse(patientId, "today")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    mockMvc
        .perform(get("/api/drafts").header("Authorization", bearer(nurseToken)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  /** 회귀: 경로 값 형식 오류가 전역 처리기의 500 으로 떨어지지 않음 */
  @Test
  void malformedIdsAre400NotServerError() throws Exception {
    getAsNurse("/api/captures/not-a-uuid/draft")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    getAsNurse("/api/drafts/not-a-uuid")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void omittedDateMeansToday() throws Exception {
    insertMatchedDraft(insertCapture(Instant.now()), "DRAFT", patientId);

    mockMvc
        .perform(
            get("/api/drafts")
                .param("emrPatientId", patientId)
                .header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));
  }

  // ---- 역할(permit-all 체인) ----

  @Test
  void headNurseIsForbiddenOnBothPaths() throws Exception {
    String headNurse = tokenOf("HEAD_NURSE");
    mockMvc
        .perform(
            get("/api/captures/" + UUID.randomUUID() + "/draft")
                .header("Authorization", bearer(headNurse)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc
        .perform(
            get("/api/drafts")
                .param("emrPatientId", patientId)
                .header("Authorization", bearer(headNurse)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void openApiContainsDraftLookupPaths() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/captures/{captureId}/draft'].get").exists())
        .andExpect(jsonPath("$.paths['/api/drafts'].get").exists());
  }

  // ---- 시드 ----

  private UUID insertCapture(Instant capturedAt) {
    UUID audioId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes,
             duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, 15000,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', 'READY')
        """,
        audioId,
        staffId,
        UUID.randomUUID(),
        "recordings/" + audioId + ".m4a");
    UUID captureId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO capture
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at)
        VALUES (?, ?, ?, ?, 'ROUNDING', ?)
        """,
        captureId,
        staffId,
        UUID.randomUUID(),
        audioId,
        Timestamp.from(capturedAt));
    return captureId;
  }

  /** 상태별 감사 컬럼(확정·복사)은 check 제약에 맞춰 채움 */
  private UUID insertMatchedDraft(UUID captureId, String status, String patient) {
    UUID draftId = UUID.randomUUID();
    boolean confirmed = !"DRAFT".equals(status);
    boolean copied = "COPIED".equals(status);
    Timestamp now = Timestamp.from(Instant.now());
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, patient_match_reason, initial_match_status,
             initial_match_method, initial_emr_patient_id,
             confirmed_at, confirmed_by, copied_at, copied_by)
        VALUES (?, ?, ?, ?, 'MATCHED', 'TAG_PROXIMITY', '가장 가까운 환자 태그와 일치',
                'MATCHED', 'TAG_PROXIMITY', ?, ?, ?, ?, ?)
        """,
        draftId,
        captureId,
        confirmed ? "CONFIRMED" : "DRAFT",
        patient,
        patient,
        confirmed ? now : null,
        confirmed ? staffId : null,
        copied ? now : null,
        copied ? staffId : null);
    if (confirmed && !"CONFIRMED".equals(status)) {
      // - 전송 상태마다 V9 제약이 요구하는 칸을 같은 UPDATE 에서 채움
      jdbcTemplate.update(
          """
          UPDATE draft
             SET status = ?,
                 sending_started_at = CASE WHEN ? = 'SENDING' THEN now() END,
                 sent_at = CASE WHEN ? = 'SENT' THEN now() END,
                 emr_record_id = CASE WHEN ? = 'SENT' THEN 'EMR-' || id END,
                 send_error = CASE WHEN ? IN ('SEND_FAILED', 'SEND_UNKNOWN') THEN 'CONNECTION_REFUSED' END
           WHERE id = ?
          """,
          status,
          status,
          status,
          status,
          status,
          draftId);
    }
    return draftId;
  }

  private UUID insertReviewRequiredDraft(UUID captureId) {
    UUID draftId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, patient_match_status, patient_match_reason,
             initial_match_status)
        VALUES (?, ?, 'DRAFT', 'REVIEW_REQUIRED', '후보 태그 없음', 'REVIEW_REQUIRED')
        """,
        draftId,
        captureId);
    return draftId;
  }

  private void insertField(UUID draftId, String fieldKey, String value) {
    jdbcTemplate.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        SELECT ?, id, capture_id, ?, ?, 'LLM', ?, 'LLM' FROM draft WHERE id = ?
        """,
        UUID.randomUUID(),
        fieldKey,
        value,
        value,
        draftId);
  }

  private static EmrPatient emrPatient(String id, EmrPatientStatus status) {
    return new EmrPatient(
        id,
        "ward-test",
        "테스트 환자",
        LocalDate.of(1940, 1, 1),
        "F",
        "305호",
        2,
        false,
        "두통",
        LocalDate.of(2026, 10, 1),
        status,
        Instant.now());
  }

  private ResultActions getAsNurse(String path) throws Exception {
    return mockMvc.perform(get(path).header("Authorization", bearer(nurseToken)));
  }

  private ResultActions listAsNurse(String patient, String date) throws Exception {
    return mockMvc.perform(
        get("/api/drafts")
            .param("emrPatientId", patient)
            .param("date", date)
            .header("Authorization", bearer(nurseToken)));
  }

  private String tokenOf(String role) {
    return tokenService
        .issue(new NurseRef(staffId, "테스트 간호사", role, "ward-test", Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }
}
