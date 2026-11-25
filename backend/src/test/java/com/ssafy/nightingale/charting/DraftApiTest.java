package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** S15P31C101-545: 시드 초안으로 조회·환자 교정·필드 수정을 검증한다. */
class DraftApiTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T545-";
  private static final String TAG_PREFIX = "T545-tag-";
  private static final Instant CAPTURED_AT = Instant.parse("2026-11-04T01:00:00Z");
  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String staffId;
  private String nurseToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    nurseToken = tokenOf(staffId, "NURSE");
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM draft_field_evidence WHERE draft_field_id IN "
            + "(SELECT f.id FROM draft_field f JOIN draft d ON d.id=f.draft_id "
            + "JOIN capture c ON c.id=d.capture_id WHERE c.staff_id LIKE ?)",
        STAFF_PREFIX + "%");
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
    jdbcTemplate.update(
        "DELETE FROM capture_candidate_tag WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM patient_link WHERE device_id IN (SELECT id FROM device WHERE code LIKE ?)",
        TAG_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM device WHERE code LIKE ?", TAG_PREFIX + "%");
  }

  @Test
  void reviewBuildsOrderedFieldsEvidenceAndUnresolvedCandidates() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    String tag = linkedTag("P-0001");
    String missingTag = TAG_PREFIX + "missing-" + UUID.randomUUID();
    insertCandidate(seed.captureId(), 1, tag);
    insertCandidate(seed.captureId(), 2, registeredDevice("nurse_phone"));
    insertCandidate(seed.captureId(), 3, missingTag);
    UUID utteranceId = insertUtterance(seed.captureId());
    UUID focusId = insertField(seed.draftId(), "focus", "두통", "LLM");
    insertEvidence(focusId, seed.captureId(), utteranceId);
    EmrPatient patient = patient("P-0001", EmrPatientStatus.ADMITTED);
    given(emrPatientClient.find("P-0001")).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted(patient.wardId())).willReturn(List.of(patient));

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.staffId").value(staffId))
        .andExpect(jsonPath("$.patientMatch.patientId").value("P-0001"))
        .andExpect(jsonPath("$.patientMatch.candidates[0].tagId").value(tag))
        .andExpect(jsonPath("$.patientMatch.candidates[0].displayName").value("테스트 환자"))
        .andExpect(jsonPath("$.patientMatch.candidates.length()").value(2))
        .andExpect(jsonPath("$.patientMatch.candidates[1].tagId").value(missingTag))
        .andExpect(jsonPath("$.patientMatch.candidates[1].patientId").doesNotExist())
        .andExpect(jsonPath("$.utterances[0].speaker").value("PATIENT"))
        .andExpect(jsonPath("$.utterances[0].annotations").isEmpty())
        .andExpect(jsonPath("$.fields[0].fieldKey").value("focus"))
        .andExpect(jsonPath("$.fields[0].required").value(true))
        .andExpect(jsonPath("$.aiFields[0].evidence[0].utteranceId").value(utteranceId.toString()))
        .andExpect(jsonPath("$.fields[1].fieldKey").value("data"))
        .andExpect(jsonPath("$.fields[1].value").doesNotExist())
        .andExpect(jsonPath("$.fields[3].fieldKey").value("response"))
        .andExpect(jsonPath("$.warnings").isEmpty())
        .andExpect(jsonPath("$.copyText").doesNotExist());
  }

  @Test
  void reviewKeeps200WhenEmrIsUnavailable() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-emr-down");
    String tag = linkedTag("P-emr-down");
    String skippedTag = linkedTag("P-skipped");
    insertCandidate(seed.captureId(), 1, tag);
    insertCandidate(seed.captureId(), 2, skippedTag);
    given(emrPatientClient.find("P-emr-down")).willThrow(new EmrUnavailableException());

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.patientMatch.candidates[0].patientId").value("P-emr-down"))
        .andExpect(jsonPath("$.patientMatch.candidates[0].displayName").doesNotExist())
        .andExpect(jsonPath("$.patientMatch.candidates[0].roomName").doesNotExist())
        .andExpect(jsonPath("$.patientMatch.candidates[1].patientId").value("P-skipped"))
        .andExpect(jsonPath("$.warnings[0].code").value("NAME_CHECK_UNAVAILABLE"));

    verify(emrPatientClient, never()).find("P-skipped");
  }

  @Test
  void anotherNurseCanReadAndEditTheDraft() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    String other = tokenOf(STAFF_PREFIX + UUID.randomUUID(), "NURSE");

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(other)))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/fields")
                .header("Authorization", bearer(other))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"fields\":[{\"fieldKey\":\"focus\",\"value\":\"통증\"}]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1));
  }

  @Test
  void reviewWarnsAboutAnotherPatientNameAndBuildsCopyTextOnlyWhenCopyable() throws Exception {
    String currentId = "P-CURRENT-" + UUID.randomUUID();
    Seed seed = seedMatchedDraft(staffId, currentId);
    insertField(seed.draftId(), "focus", "낙상 후 관찰", "LLM");
    insertField(seed.draftId(), "data", "김다른 환자와 혼동 가능", "LLM");
    insertField(seed.draftId(), "response", "안정", "LLM");
    EmrPatient current = patient(currentId, EmrPatientStatus.ADMITTED);
    EmrPatient other =
        new EmrPatient(
            "P-OTHER-" + UUID.randomUUID(),
            current.wardId(),
            "김다른",
            LocalDate.of(1941, 1, 1),
            "F",
            "306호",
            1,
            false,
            "고혈압",
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    given(emrPatientClient.find(currentId)).willReturn(Optional.of(current));
    given(emrPatientClient.listAdmitted(current.wardId())).willReturn(List.of(current, other));

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings[0].code").value("OTHER_PATIENT_NAME"))
        .andExpect(jsonPath("$.warnings[0].fieldKey").value("data"))
        .andExpect(jsonPath("$.warnings[0].name").value("김다른"))
        .andExpect(jsonPath("$.copyText").doesNotExist());

    jdbcTemplate.update(
        "UPDATE draft SET status='SEND_FAILED', send_error='CONNECTION_REFUSED', confirmed_at=now(), confirmed_by=?, version=1 WHERE id=?",
        staffId,
        seed.draftId());
    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.copyText").value("Focus: 낙상 후 관찰\nD: 김다른 환자와 혼동 가능\nR: 안정"));
  }

  @Test
  void currentPatientNameDoesNotTriggerAWarningForAShorterOtherPatientName() throws Exception {
    String currentId = "P-CURRENT-NAME-" + UUID.randomUUID();
    Seed seed = seedMatchedDraft(staffId, currentId);
    insertField(seed.draftId(), "data", "김민수 환자 상태 안정", "LLM");
    EmrPatient current =
        new EmrPatient(
            currentId,
            "ward-name-check",
            "김민수",
            LocalDate.of(1940, 1, 1),
            "M",
            "305호",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    EmrPatient shorterOtherName =
        new EmrPatient(
            "P-SHORT-NAME-" + UUID.randomUUID(),
            current.wardId(),
            "김민",
            LocalDate.of(1941, 1, 1),
            "M",
            "306호",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    given(emrPatientClient.find(currentId)).willReturn(Optional.of(current));
    given(emrPatientClient.listAdmitted(current.wardId()))
        .willReturn(List.of(current, shorterOtherName));

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings").isEmpty());
  }

  @Test
  void longerOtherPatientNameStillTriggersAWarningWhenItContainsCurrentPatientName()
      throws Exception {
    String currentId = "P-SHORT-CURRENT-NAME-" + UUID.randomUUID();
    Seed seed = seedMatchedDraft(staffId, currentId);
    insertField(seed.draftId(), "data", "김민수 환자 상태 확인", "LLM");
    EmrPatient current =
        new EmrPatient(
            currentId,
            "ward-reverse-name-check",
            "김민",
            LocalDate.of(1940, 1, 1),
            "M",
            "305호",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    EmrPatient longerOtherName =
        new EmrPatient(
            "P-LONGER-NAME-" + UUID.randomUUID(),
            current.wardId(),
            "김민수",
            LocalDate.of(1941, 1, 1),
            "M",
            "306호",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    given(emrPatientClient.find(currentId)).willReturn(Optional.of(current));
    given(emrPatientClient.listAdmitted(current.wardId()))
        .willReturn(List.of(current, longerOtherName));

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings[0].code").value("OTHER_PATIENT_NAME"))
        .andExpect(jsonPath("$.warnings[0].fieldKey").value("data"))
        .andExpect(jsonPath("$.warnings[0].name").value("김민수"));
  }

  @Test
  void missingCurrentPatientDoesNotPretendThatEmrIsUnavailable() throws Exception {
    String patientId = "P-MISSING-NAME-CHECK-" + UUID.randomUUID();
    Seed seed = seedMatchedDraft(staffId, patientId);
    insertField(seed.draftId(), "data", "이름 검사 대상", "LLM");
    given(emrPatientClient.find(patientId)).willReturn(Optional.empty());

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings").isEmpty());
  }

  @Test
  void manualPatientAssignmentAllowsAnyExistingEmrPatientAndKeepsInitialMatch() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    EmrPatient discharged = patient("P-OTHER-WARD", EmrPatientStatus.DISCHARGED);
    given(emrPatientClient.find("P-OTHER-WARD")).willReturn(Optional.of(discharged));

    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/patient")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"patientId\":\"P-OTHER-WARD\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1));

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            """
            SELECT emr_patient_id, patient_match_status, patient_match_method,
                   patient_match_reason, initial_emr_patient_id, initial_match_method, version
              FROM draft WHERE id = ?
            """,
            seed.draftId());
    assertThat(row)
        .containsEntry("emr_patient_id", "P-OTHER-WARD")
        .containsEntry("patient_match_status", "MATCHED")
        .containsEntry("patient_match_method", "MANUAL")
        .containsEntry("patient_match_reason", "간호사 직접 지정")
        .containsEntry("initial_emr_patient_id", "P-0001")
        .containsEntry("initial_match_method", "TAG_PROXIMITY")
        .containsEntry("version", 1);
  }

  @Test
  void nurseEditPreservesInitialValueAndEvidenceButHidesEvidenceFromReview() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    UUID utteranceId = insertUtterance(seed.captureId());
    UUID dataId = insertField(seed.draftId(), "data", "처음 값", "LLM");
    insertEvidence(dataId, seed.captureId(), utteranceId);

    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/fields")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"version\":0,\"fields\":[{\"fieldKey\":\"data\",\"value\":\"간호사 수정 값\"}]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.version").value(1));

    Map<String, Object> field =
        jdbcTemplate.queryForMap(
            "SELECT value, source, initial_value, initial_source FROM draft_field WHERE id = ?",
            dataId);
    assertThat(field)
        .containsEntry("value", "간호사 수정 값")
        .containsEntry("source", "NURSE_EDIT")
        .containsEntry("initial_value", "처음 값")
        .containsEntry("initial_source", "LLM");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM draft_field_evidence WHERE draft_field_id = ?",
                Integer.class,
                dataId))
        .isEqualTo(1);

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(nurseToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fields[1].source").value("NURSE_EDIT"))
        .andExpect(jsonPath("$.fields[1].evidence").isEmpty());
  }

  @Test
  void duplicateFieldAndStaleVersionAreRejectedWithoutPartialChanges() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");

    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/fields")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"version\":0,\"fields\":[{\"fieldKey\":\"focus\",\"value\":\"A\"},{\"fieldKey\":\"focus\",\"value\":\"B\"}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_FIELD_DUPLICATED"));
    assertThat(versionOf(seed.draftId())).isZero();

    jdbcTemplate.update("UPDATE draft SET version = 1 WHERE id = ?", seed.draftId());
    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/fields")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"fields\":[{\"fieldKey\":\"focus\",\"value\":\"통증\"}]}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_VERSION_CONFLICT"))
        .andExpect(jsonPath("$.details.currentVersion").value(1));
  }

  @Test
  void fieldUpdatesKeepSourceClearCreateAndRejectUnknownKeys() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    UUID focusId = insertField(seed.draftId(), "focus", "같은 값", "LLM");

    patchFields(seed.draftId(), 0, "focus", "같은 값").andExpect(status().isOk());
    assertThat(fieldRow(focusId)).containsEntry("value", "같은 값").containsEntry("source", "LLM");

    patchFields(seed.draftId(), 1, "focus", "   ").andExpect(status().isOk());
    assertThat(fieldRow(focusId)).containsEntry("value", null).containsEntry("source", null);

    patchFields(seed.draftId(), 2, "action", "새 필드").andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT value, source FROM draft_field WHERE draft_id = ? AND field_key = 'action'",
                seed.draftId()))
        .containsEntry("value", "새 필드")
        .containsEntry("source", "NURSE_EDIT");

    patchFields(seed.draftId(), 3, "unknown", "값")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_FIELD_UNKNOWN"));
    assertThat(versionOf(seed.draftId())).isEqualTo(3);
  }

  @Test
  void fieldUpdatesRejectValuesLongerThanTheSharedLimits() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");

    patchFields(seed.draftId(), 0, "focus", "가".repeat(ChartingFieldLimits.FOCUS_MAX_LENGTH + 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FIELD_VALUE_TOO_LONG"))
        .andExpect(jsonPath("$.details.fieldKey").value("focus"))
        .andExpect(jsonPath("$.details.maxLength").value(ChartingFieldLimits.FOCUS_MAX_LENGTH));
    patchFields(seed.draftId(), 0, "data", "가".repeat(ChartingFieldLimits.OTHER_MAX_LENGTH + 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FIELD_VALUE_TOO_LONG"))
        .andExpect(jsonPath("$.details.fieldKey").value("data"))
        .andExpect(jsonPath("$.details.maxLength").value(ChartingFieldLimits.OTHER_MAX_LENGTH));
    assertThat(versionOf(seed.draftId())).isZero();
  }

  @Test
  void confirmedDraftAndMissingPatientAreRejected() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    given(emrPatientClient.find("P-NOT-FOUND")).willReturn(Optional.empty());

    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/patient")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"patientId\":\"P-NOT-FOUND\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
    assertThat(versionOf(seed.draftId())).isZero();

    jdbcTemplate.update(
        "UPDATE draft SET status = 'CONFIRMED', confirmed_at = now(), confirmed_by = ? WHERE id = ?",
        staffId,
        seed.draftId());
    patchFields(seed.draftId(), 0, "focus", "수정 불가")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_EDITABLE"));
  }

  @Test
  void concurrentFieldCreationReturnsOneSuccessAndOneConflict() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    CountDownLatch bothValidated = new CountDownLatch(2);
    willAnswer(
            invocation -> {
              bothValidated.countDown();
              if (!bothValidated.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("두 요청이 조건부 UPDATE 앞에 함께 도달하지 못함");
              }
              return invocation.callRealMethod();
            })
        .given(templateCatalog)
        .contains(TemplateType.ROUNDING, "action");

    List<Integer> statuses =
        runTogether(
            2,
            () ->
                patchFields(seed.draftId(), 0, "action", "동시 생성")
                    .andReturn()
                    .getResponse()
                    .getStatus());

    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    assertThat(versionOf(seed.draftId())).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM draft_field WHERE draft_id = ? AND field_key = 'action'",
                Integer.class,
                seed.draftId()))
        .isOne();
  }

  // 포트폴리오 검증: 같은 버전으로 20명이 동시에 저장하면 1건만 반영되고 19건은 버전 충돌
  @Test
  void twentyNursesSavingTheSameVersionLetOnlyOneWin() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    java.util.concurrent.atomic.AtomicInteger nurse =
        new java.util.concurrent.atomic.AtomicInteger();

    List<Integer> statuses =
        runTogether(
            20,
            () ->
                patchFields(seed.draftId(), 0, "focus", "간호사 " + nurse.incrementAndGet())
                    .andReturn()
                    .getResponse()
                    .getStatus());

    assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
    assertThat(statuses).filteredOn(s -> s == 409).hasSize(19);
    assertThat(versionOf(seed.draftId())).isOne();
  }

  @Test
  void concurrentPatientAssignmentReturnsOneSuccessAndOneConflict() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");
    String patientId = "P-CONCURRENT-" + UUID.randomUUID();
    EmrPatient patient = patient(patientId, EmrPatientStatus.DISCHARGED);
    CountDownLatch bothLookedUp = new CountDownLatch(2);
    given(emrPatientClient.find(patientId))
        .willAnswer(
            invocation -> {
              bothLookedUp.countDown();
              if (!bothLookedUp.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("두 요청이 EMR 조회에 함께 도달하지 못함");
              }
              return Optional.of(patient);
            });

    List<Integer> statuses =
        runTogether(
            2,
            () -> patchPatient(seed.draftId(), 0, patientId).andReturn().getResponse().getStatus());

    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    assertThat(versionOf(seed.draftId())).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT emr_patient_id FROM draft WHERE id = ?", String.class, seed.draftId()))
        .isEqualTo(patientId);
    verify(emrPatientClient, times(2)).find(patientId);
  }

  @Test
  void draftRoutesRequireNurseAuthentication() throws Exception {
    Seed seed = seedMatchedDraft(staffId, "P-0001");

    mockMvc.perform(get("/api/drafts/" + seed.draftId())).andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/drafts/" + seed.draftId())
                .header("Authorization", bearer(tokenOf(staffId, "HEAD_NURSE"))))
        .andExpect(status().isForbidden());
  }

  @Test
  void openApiContainsAllDraftReviewPaths() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.paths['/api/drafts/{draftId}'].get.responses['200'].content").exists())
        .andExpect(
            jsonPath("$.paths['/api/drafts/{draftId}/patient'].patch.responses['409']").exists())
        .andExpect(
            jsonPath("$.paths['/api/drafts/{draftId}/fields'].patch.responses['400']").exists());
  }

  private Seed seedMatchedDraft(String owner, String patientId) {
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
        owner,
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
        owner,
        UUID.randomUUID(),
        audioId,
        Timestamp.from(CAPTURED_AT));
    UUID draftId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, patient_match_reason, initial_match_status,
             initial_match_method, initial_emr_patient_id)
        VALUES (?, ?, 'DRAFT', ?, 'MATCHED', 'TAG_PROXIMITY', '가장 가까운 환자 태그와 일치',
                'MATCHED', 'TAG_PROXIMITY', ?)
        """,
        draftId,
        captureId,
        patientId,
        patientId);
    return new Seed(captureId, draftId);
  }

  private String linkedTag(String patientId) {
    String code = TAG_PREFIX + UUID.randomUUID();
    UUID deviceId = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO device (id, code, kind) VALUES (?, ?, 'patient_tag')", deviceId, code);
    jdbcTemplate.update(
        "INSERT INTO patient_link (id, emr_patient_id, device_id, linked_at) VALUES (?, ?, ?, ?)",
        UUID.randomUUID(),
        patientId,
        deviceId,
        Timestamp.from(CAPTURED_AT.minusSeconds(60)));
    return code;
  }

  /** 환자 태그가 아닌 등록 장치(간호사 폰·앵커). 후보 응답에서 빠져야 함 */
  private String registeredDevice(String kind) {
    String code = TAG_PREFIX + kind + "-" + UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO device (id, code, kind) VALUES (?, ?, ?)", UUID.randomUUID(), code, kind);
    return code;
  }

  private void insertCandidate(UUID captureId, int order, String tagId) {
    jdbcTemplate.update(
        "INSERT INTO capture_candidate_tag (id, capture_id, candidate_order, tag_id) VALUES (?, ?, ?, ?)",
        UUID.randomUUID(),
        captureId,
        order,
        tagId);
  }

  private UUID insertUtterance(UUID captureId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO utterance
            (id, capture_id, sequence, speaker_label, speaker, text, start_ms, end_ms, confidence)
        VALUES (?, ?, 1, 'SPEAKER_1', 'PATIENT', '오늘 아침부터 머리가 아파요.', 0, 3200, 0.94)
        """,
        id,
        captureId);
    return id;
  }

  private UUID insertField(UUID draftId, String fieldKey, String value, String source) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        SELECT ?, id, capture_id, ?, ?, ?, ?, ? FROM draft WHERE id = ?
        """,
        id,
        fieldKey,
        value,
        source,
        value,
        source,
        draftId);
    return id;
  }

  private void insertEvidence(UUID fieldId, UUID captureId, UUID utteranceId) {
    jdbcTemplate.update(
        """
        INSERT INTO draft_field_evidence
            (id, draft_field_id, capture_id, utterance_id, start_ms, end_ms)
        VALUES (?, ?, ?, ?, 0, 3200)
        """,
        UUID.randomUUID(),
        fieldId,
        captureId,
        utteranceId);
  }

  private int versionOf(UUID draftId) {
    return jdbcTemplate.queryForObject(
        "SELECT version FROM draft WHERE id = ?", Integer.class, draftId);
  }

  private Map<String, Object> fieldRow(UUID fieldId) {
    return jdbcTemplate.queryForMap("SELECT value, source FROM draft_field WHERE id = ?", fieldId);
  }

  private org.springframework.test.web.servlet.ResultActions patchFields(
      UUID draftId, int version, String fieldKey, String value) throws Exception {
    String escapedValue = value == null ? "null" : "\"" + value + "\"";
    return mockMvc.perform(
        patch("/api/drafts/" + draftId + "/fields")
            .header("Authorization", bearer(nurseToken))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"version\":"
                    + version
                    + ",\"fields\":[{\"fieldKey\":\""
                    + fieldKey
                    + "\",\"value\":"
                    + escapedValue
                    + "}]}"));
  }

  private org.springframework.test.web.servlet.ResultActions patchPatient(
      UUID draftId, int version, String patientId) throws Exception {
    return mockMvc.perform(
        patch("/api/drafts/" + draftId + "/patient")
            .header("Authorization", bearer(nurseToken))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\":" + version + ",\"patientId\":\"" + patientId + "\"}"));
  }

  private static <T> List<T> runTogether(int callers, Callable<T> call) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    try {
      List<Future<T>> futures = new java.util.ArrayList<>();
      for (int i = 0; i < callers; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<T> results = new java.util.ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(10, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  private String tokenOf(String staff, String role) {
    return tokenService
        .issue(new NurseRef(staff, "테스트 간호사", role, "ward-test", Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  private static EmrPatient patient(String patientId, EmrPatientStatus status) {
    return new EmrPatient(
        patientId,
        "other-ward",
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

  private record Seed(UUID captureId, UUID draftId) {}
}
