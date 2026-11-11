package com.ssafy.nightingale.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.dto.DraftReadyMessage;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
 * S15P31C101-593: 병동 미처리 목록. EMR 은 가짜, 경보·초안은 실제 PostgreSQL
 *
 * <ul>
 *   <li>테스트마다 새 병동 코드: EMR 명단 메모리 캐시·다른 테스트 행과 섞이지 않게
 * </ul>
 */
class PendingApiTest extends AbstractIntegrationTest {

  private static final String PREFIX = "T593-";
  private static final Instant CAPTURED_AT = Instant.parse("2026-11-07T01:00:00Z");

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String ward;
  private String otherWard;
  private String staffId;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    ward = PREFIX + "W-" + UUID.randomUUID();
    otherWard = PREFIX + "W-" + UUID.randomUUID();
    staffId = PREFIX + UUID.randomUUID();
    insertWard(ward);
    insertWard(otherWard);
  }

  @AfterEach
  void cleanUp() {
    String staff = PREFIX + "%";
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE draft_id IN (SELECT d.id FROM draft d JOIN capture c ON"
            + " c.id = d.capture_id WHERE c.staff_id LIKE ?)",
        staff);
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        staff);
    jdbcTemplate.update(
        "DELETE FROM utterance WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        staff);
    jdbcTemplate.update(
        "DELETE FROM capture_candidate_tag WHERE capture_id IN (SELECT id FROM capture WHERE"
            + " staff_id LIKE ?)",
        staff);
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", staff);
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", staff);
    jdbcTemplate.update(
        "DELETE FROM patient_link WHERE device_id IN (SELECT id FROM device WHERE code LIKE ?)",
        staff);
    jdbcTemplate.update("DELETE FROM device WHERE code LIKE ?", staff);
    jdbcTemplate.update("DELETE FROM alert WHERE event_id LIKE ?", staff);
    jdbcTemplate.update("DELETE FROM ward WHERE code LIKE ?", staff);
  }

  @Test
  void listsEachKindOfTheWardInOrderAndLeavesTheRestOut() throws Exception {
    String patient = PREFIX + "P-" + UUID.randomUUID();
    String outsider = PREFIX + "P-" + UUID.randomUUID();
    givenAdmitted(patient);

    UUID openAlert = insertAlert(ward, "OPEN", patient, CAPTURED_AT);
    insertAlert(ward, "CONFIRMED", patient, CAPTURED_AT);
    insertAlert(otherWard, "OPEN", patient, CAPTURED_AT);
    // - 간호사가 도착한 낙상 경보는 대응 중(앱에 낙상 맞음 없음, 후속 기록 확정 때 닫힘) → 빠짐
    UUID arrived = insertAlert(ward, "OPEN", patient, CAPTURED_AT);
    jdbcTemplate.update(
        "UPDATE alert SET arrived_by = ?, arrived_at = ? WHERE id = ?",
        staffId,
        Timestamp.from(CAPTURED_AT.plusSeconds(60)),
        arrived);

    UUID unboundCapture = insertCapture(ward);
    insertDraft(unboundCapture, null, "DRAFT");
    insertUtterance(unboundCapture, 1, "어르신, 밤사이 불편한 데 있으셨어요?");
    insertUtterance(unboundCapture, 2, "머리가 아파요.");
    insertCandidate(unboundCapture, 1, linkedTag(patient));
    insertDraft(insertCapture(otherWard), null, "DRAFT");

    // - 검토 대기·복사 필요는 접수 병동이 아니라 환자 병동 기준
    UUID review = insertDraft(insertCapture(otherWard), patient, "DRAFT");
    UUID failed = insertDraft(insertCapture(otherWard), patient, "SEND_FAILED");
    insertDraft(insertCapture(ward), patient, "SEND_UNKNOWN");
    insertDraft(insertCapture(ward), patient, "CONFIRMED");
    // - 다른 병동 접수 + 이 병동에 없는 환자 → 빠짐
    insertDraft(insertCapture(otherWard), outsider, "DRAFT");

    pending(ward)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(4))
        .andExpect(jsonPath("$.items[0].kind").value("unconfirmed_event"))
        .andExpect(jsonPath("$.items[0].eventId").value(openAlert.toString()))
        .andExpect(jsonPath("$.items[0].eventKind").value("fall"))
        .andExpect(jsonPath("$.items[0].emrPatientId").value(patient))
        .andExpect(jsonPath("$.items[1].kind").value("binding_needed"))
        .andExpect(jsonPath("$.items[1].id").value("binding:" + unboundCapture))
        .andExpect(jsonPath("$.items[1].dictationId").value(unboundCapture.toString()))
        // - draftId 는 주지 않음(웹이 환자 선택 뒤 처음 보는 draft_review 를 기다림)
        .andExpect(jsonPath("$.items[1].draftId").doesNotExist())
        .andExpect(jsonPath("$.items[1].nurseName").value(staffId))
        .andExpect(jsonPath("$.items[1].text").value("어르신, 밤사이 불편한 데 있으셨어요? 머리가 아파요."))
        .andExpect(jsonPath("$.items[1].candidates[0].emrPatientId").value(patient))
        .andExpect(jsonPath("$.items[1].candidates[0].name").value("김영희"))
        .andExpect(jsonPath("$.items[1].candidates[0].roomLabel").value("301"))
        .andExpect(jsonPath("$.items[1].candidates[0].bedLabel").value("1"))
        .andExpect(jsonPath("$.items[2].kind").value("draft_review"))
        .andExpect(jsonPath("$.items[2].draftId").value(review.toString()))
        .andExpect(jsonPath("$.items[2].emrPatientId").value(patient))
        .andExpect(jsonPath("$.items[2].staffId").value(staffId))
        .andExpect(jsonPath("$.items[3].kind").value("uncopied_record"))
        .andExpect(jsonPath("$.items[3].draftId").value(failed.toString()))
        .andExpect(jsonPath("$.items[3].staffId").value(staffId))
        .andExpect(jsonPath("$.items[3].confirmedAt").exists());
  }

  @Test
  void reviewItemsAlsoIncludeDraftsDictatedInThisWardOnlyOnce() throws Exception {
    String patient = PREFIX + "P-" + UUID.randomUUID();
    String outsider = PREFIX + "P-" + UUID.randomUUID();
    givenAdmitted(patient);
    // - 이 병동 간호사가 다른 병동 환자를 구술: 접수 병동에도 알림이 가므로 이 목록에도 나와야 함
    UUID dictatedHere = insertDraft(insertCapture(ward), outsider, "DRAFT");
    // - 이 병동 환자 + 이 병동 접수: 두 기준 모두 해당해도 한 번
    UUID both = insertDraft(insertCapture(ward), patient, "DRAFT");

    pending(ward)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(
            jsonPath("$.items[?(@.draftId == '" + dictatedHere + "')].kind").value("draft_review"))
        .andExpect(jsonPath("$.items[?(@.draftId == '" + both + "')].kind").value("draft_review"));
  }

  @Test
  void choosingAPatientTurnsTheBindingItemIntoAReviewItemAndAnnouncesIt() throws Exception {
    String patient = PREFIX + "P-" + UUID.randomUUID();
    givenAdmitted(patient);
    UUID capture = insertCapture(ward);
    UUID draftId = insertDraft(capture, null, "DRAFT");

    resolve(capture, patient).andExpect(status().isAccepted());

    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT emr_patient_id, patient_match_status, patient_match_method FROM draft"
                    + " WHERE id = ?",
                draftId))
        .containsEntry("emr_patient_id", patient)
        .containsEntry("patient_match_status", "MATCHED")
        .containsEntry("patient_match_method", "MANUAL");
    // - 환자 병동과 접수 병동이 같아 한 번
    verify(realtimePublisher)
        .broadcast(ward, ChartingMessageTypes.DRAFT_READY, new DraftReadyMessage(draftId, patient));
    pending(ward)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].kind").value("draft_review"))
        .andExpect(jsonPath("$.items[0].draftId").value(draftId.toString()))
        .andExpect(jsonPath("$.items[0].emrPatientId").value(patient));
  }

  @Test
  void aResolvedDictationCannotBeResolvedAgain() throws Exception {
    String patient = PREFIX + "P-" + UUID.randomUUID();
    givenAdmitted(patient);
    UUID capture = insertCapture(ward);
    insertDraft(capture, null, "DRAFT");
    resolve(capture, patient).andExpect(status().isAccepted());

    resolve(capture, patient)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DICTATION_ALREADY_RESOLVED"));
  }

  @Test
  void dictationWithoutADraftYetIsNotFound() throws Exception {
    resolve(insertCapture(ward), PREFIX + "P-none")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));
  }

  @Test
  void longDictationIsCutToAPreview() throws Exception {
    givenAdmitted(PREFIX + "P-" + UUID.randomUUID());
    UUID capture = insertCapture(ward);
    insertDraft(capture, null, "DRAFT");
    insertUtterance(capture, 1, "가".repeat(100));

    pending(ward)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].text").value("가".repeat(80) + "…"));
  }

  @Test
  void anotherWardIsForbidden() throws Exception {
    mockMvc
        .perform(
            get("/api/wards/" + otherWard + "/pending")
                .header("Authorization", "Bearer " + token(ward)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void unknownWardIsNotFound() throws Exception {
    String unknown = PREFIX + "W-none-" + UUID.randomUUID();

    pending(unknown)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  @Test
  void wardWhoseRosterWasNeverReadIsServiceUnavailableWhileTheEmrIsDown() throws Exception {
    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());

    pending(ward)
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  private ResultActions resolve(UUID captureId, String patient) throws Exception {
    return mockMvc.perform(
        post("/api/dictations/" + captureId + "/resolve")
            .header("Authorization", "Bearer " + token(ward))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"emrPatientId\":\"" + patient + "\"}"));
  }

  private ResultActions pending(String wardCode) throws Exception {
    return mockMvc.perform(
        get("/api/wards/" + wardCode + "/pending")
            .header("Authorization", "Bearer " + token(wardCode)));
  }

  private String token(String wardCode) {
    return tokenService
        .issue(new NurseRef(staffId, "테스트 간호사", "NURSE", wardCode, Shift.DAY), Instant.now())
        .value();
  }

  /** {@code patient} 를 이 병동 입원 환자로(김영희, 301호 1번 침상) */
  private void givenAdmitted(String patient) {
    EmrPatient admitted =
        new EmrPatient(
            patient,
            ward,
            "김영희",
            LocalDate.of(1940, 1, 1),
            "F",
            "301",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.parse("2026-11-01T00:00:00Z"));
    given(emrPatientClient.find(patient)).willReturn(Optional.of(admitted));
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(admitted));
  }

  private void insertWard(String code) {
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, ?)", code, code);
  }

  private UUID insertAlert(String wardCode, String status, String patient, Instant occurredAt) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO alert (event_id, type, status, source, occurred_at, emr_patient_id, ward_id)
        VALUES (?, 'FALL', ?, 'AUTO', ?, ?, (SELECT id FROM ward WHERE code = ?))
        RETURNING id
        """,
        UUID.class,
        PREFIX + UUID.randomUUID(),
        status,
        Timestamp.from(occurredAt),
        patient,
        wardCode);
  }

  private UUID insertCapture(String wardCode) {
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
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at, ward_id)
        VALUES (?, ?, ?, ?, 'ROUNDING', ?, ?)
        """,
        captureId,
        staffId,
        UUID.randomUUID(),
        audioId,
        Timestamp.from(CAPTURED_AT),
        wardCode);
    return captureId;
  }

  /** {@code patient} 가 null 이면 환자 미정(REVIEW_REQUIRED). 상태마다 제약이 요구하는 칸을 채움 */
  private UUID insertDraft(UUID captureId, String patient, String status) {
    UUID draftId = UUID.randomUUID();
    if (patient == null) {
      jdbcTemplate.update(
          """
          INSERT INTO draft
              (id, capture_id, status, patient_match_status, initial_match_status)
          VALUES (?, ?, 'DRAFT', 'REVIEW_REQUIRED', 'REVIEW_REQUIRED')
          """,
          draftId,
          captureId);
      return draftId;
    }
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, initial_match_status, initial_match_method,
             initial_emr_patient_id)
        VALUES (?, ?, 'DRAFT', ?, 'MATCHED', 'TAG_PROXIMITY', 'MATCHED', 'TAG_PROXIMITY', ?)
        """,
        draftId,
        captureId,
        patient,
        patient);
    if (!"DRAFT".equals(status)) {
      jdbcTemplate.update(
          """
          UPDATE draft
             SET status = ?, confirmed_at = now(), confirmed_by = ?, version = 1,
                 send_error = CASE WHEN ? IN ('SEND_FAILED', 'SEND_UNKNOWN') THEN 'VALIDATION_FAILED' END,
                 send_uncertain = (? = 'SEND_UNKNOWN')
           WHERE id = ?
          """,
          status,
          staffId,
          status,
          status,
          draftId);
    }
    return draftId;
  }

  private void insertUtterance(UUID captureId, int sequence, String text) {
    jdbcTemplate.update(
        """
        INSERT INTO utterance
            (id, capture_id, sequence, speaker_label, speaker, text, start_ms, end_ms, confidence)
        VALUES (?, ?, ?, ?, 'PATIENT', ?, ?, ?, 0.9)
        """,
        UUID.randomUUID(),
        captureId,
        sequence,
        "SPEAKER_" + sequence,
        text,
        sequence * 1000L,
        sequence * 1000L + 500);
  }

  private String linkedTag(String patient) {
    String code = PREFIX + "tag-" + UUID.randomUUID();
    UUID deviceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO device (id, code, kind) VALUES (?, ?, 'patient_tag')", deviceId, code);
    jdbcTemplate.update(
        "INSERT INTO patient_link (id, emr_patient_id, device_id, linked_at) VALUES (?, ?, ?, ?)",
        UUID.randomUUID(),
        patient,
        deviceId,
        Timestamp.from(CAPTURED_AT.minusSeconds(60)));
    return code;
  }

  private void insertCandidate(UUID captureId, int order, String tagId) {
    jdbcTemplate.update(
        "INSERT INTO capture_candidate_tag (id, capture_id, candidate_order, tag_id) VALUES (?, ?,"
            + " ?, ?)",
        UUID.randomUUID(),
        captureId,
        order,
        tagId);
  }
}
