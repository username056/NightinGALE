package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.service.DraftConfirmWriter;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.safety.AlertClosedEvent;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.ConfirmResult;
import com.ssafy.nightingale.safety.SafetyMessageTypes;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/** S15P31C101-330: 확정·낙상 경보 종료·복사 완료의 실제 DB/트랜잭션 계약. */
class DraftConfirmApiTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T330-";
  private static final String EVENT_PREFIX = "T330-EVENT-";
  private static final String WARD = "ward-3";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private AlertService alertService;
  @Autowired private DraftConfirmWriter draftConfirmWriter;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;

  private MockMvc mockMvc;
  private String staffId;
  private String token;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    token = tokenOf(staffId, "NURSE");
  }

  @AfterEach
  void cleanUp() throws InterruptedException {
    // - 확정하면 전송 worker 가 다른 스레드에서 초안을 갱신 → 끝난 뒤에 지움
    awaitEmrSendIdle();
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE draft_id IN (SELECT d.id FROM draft d JOIN capture c ON c.id=d.capture_id WHERE c.staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM alert WHERE event_id LIKE ?", EVENT_PREFIX + "%");
  }

  @Test
  void confirmsMatchedDraftAndMakesFieldsNotEditable() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING, "P-330", null, true);
    insertField(seed.draftId(), "focus", "통증");
    Instant before = updatedAt(seed.draftId());

    confirm(seed.draftId(), 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED"))
        .andExpect(jsonPath("$.confirmedBy").value(staffId));

    Map<String, Object> row = draftRow(seed.draftId());
    // - 상태는 전송 worker 가 곧바로 SENDING 등으로 바꿔서 확정 감사 정보로 확인. 전송은 version 을 올리지 않음
    assertThat(row).containsEntry("confirmed_by", staffId).containsEntry("version", 1);
    assertThat(row.get("confirmed_at")).isNotNull();
    assertThat(((Timestamp) row.get("updated_at")).toInstant()).isAfter(before);

    mockMvc
        .perform(
            patch("/api/drafts/" + seed.draftId() + "/fields")
                .header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"fields\":[{\"fieldKey\":\"focus\",\"value\":\"수정\"}]}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_EDITABLE"));
  }

  @Test
  void missingPatientAndFocusAreRejected() throws Exception {
    Seed unassigned = seed(TemplateType.ROUNDING, null, null, false);
    insertField(unassigned.draftId(), "focus", "통증");
    confirm(unassigned.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_PATIENT_NOT_ASSIGNED"));

    Seed noFocus = seed(TemplateType.ROUNDING, "P-330", null, true);
    confirm(noFocus.draftId(), 0)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FOCUS_REQUIRED"));
  }

  @Test
  void missingDraftAndStaleVersionAreRejected() throws Exception {
    confirm(UUID.randomUUID(), 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));

    Seed seed = seed(TemplateType.ROUNDING, "P-330", null, true);
    insertField(seed.draftId(), "focus", "통증");
    confirm(seed.draftId(), 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_VERSION_CONFLICT"));
  }

  @Test
  void openAlertIsFinalizedByDashboardAndConfirmedAlertWithoutPatientCanClose() throws Exception {
    UUID openAlert = createAlert("P-FALL");
    Seed openFollowup = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", openAlert, true);
    insertField(openFollowup.draftId(), "focus", "낙상 후 관찰");
    confirm(openFollowup.draftId(), 0).andExpect(status().isOk());
    // 커밋 뒤 자동 EMR 전송기가 즉시 SENDING/SENT로 옮길 수 있으므로 확정 감사정보를 본다.
    assertThat(draftRow(openFollowup.draftId())).containsEntry("confirmed_by", staffId);
    assertThat(alertRow(openAlert))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "FALL")
        .containsEntry("confirmed_by", staffId);

    UUID unassignedAlert = confirmedAlert(null);
    Seed unassignedFollowup = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", unassignedAlert, true);
    insertField(unassignedFollowup.draftId(), "focus", "환자 확인 후 기록");
    confirm(unassignedFollowup.draftId(), 0).andExpect(status().isOk());
    assertThat(alertRow(unassignedAlert)).containsEntry("status", "CLOSED");
  }

  /** 낙상 후속 초안의 AI 참고본 Focus 는 대화와 상관없이 "낙상". 간호사 작성본은 비워 두고(웹이 미리 채움) DB 에도 쓰지 않는다 */
  @Test
  void fallFollowupReviewShowsFallAsTheAiFocus() throws Exception {
    UUID alertId = createAlert("P-FALL");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);

    mockMvc
        .perform(get("/api/drafts/" + seed.draftId()).header("Authorization", bearer(token)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.aiFields[0].fieldKey").value("focus"))
        .andExpect(jsonPath("$.aiFields[0].value").value("낙상"))
        .andExpect(jsonPath("$.aiFields[0].source").value("PATIENT_INFO"))
        .andExpect(jsonPath("$.aiFields[1].value").isEmpty())
        .andExpect(jsonPath("$.fields[0].value").isEmpty());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM draft_field WHERE draft_id = ? AND initial_value IS NOT NULL",
                Integer.class,
                seed.draftId()))
        .isZero();
  }

  /** 경보 확인자·시각은 대시보드에서 확정한 간호사가 아니라 현장에서 구술한 간호사와 구술 시각 */
  @Test
  void openAlertClosedByFollowupRecordsTheDictatingNurse() throws Exception {
    UUID alertId = createAlert("P-FALL");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    insertField(seed.draftId(), "focus", "낙상 후 관찰");
    String dictatingNurse = STAFF_PREFIX + "dictator-" + UUID.randomUUID();
    Instant dictatedAt = occurredAt(alertId).plusSeconds(30);
    // 접수 음성은 접수한 간호사 소유여야 한다(fk_capture_audio_asset_owner). 구술 간호사 소유 음성으로 바꿔 단다
    UUID dictatedAudio = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes,
             duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, 15000,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', 'READY')
        """,
        dictatedAudio,
        dictatingNurse,
        UUID.randomUUID(),
        "recordings/" + dictatedAudio + ".m4a");
    jdbcTemplate.update(
        "UPDATE capture SET staff_id = ?, audio_asset_id = ?, captured_at = ? WHERE id = ?",
        dictatingNurse,
        dictatedAudio,
        Timestamp.from(dictatedAt),
        seed.captureId());

    confirm(seed.draftId(), 0).andExpect(status().isOk());

    Map<String, Object> alert =
        jdbcTemplate.queryForMap(
            "SELECT status, result, confirmed_by, confirmed_at FROM alert WHERE id=?", alertId);
    assertThat(alert)
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "FALL")
        .containsEntry("confirmed_by", dictatingNurse);
    assertThat(((Timestamp) alert.get("confirmed_at")).toInstant()).isEqualTo(dictatedAt);
    assertThat(draftRow(seed.draftId())).containsEntry("confirmed_by", staffId);
  }

  /** 경보 전부터 곁에서 녹음했으면 구술 시각이 발생보다 앞선다. 확인 시각은 발생 시각으로 남긴다 */
  @Test
  void followupDictatedBeforeTheAlertRecordsTheOccurrenceAsConfirmation() throws Exception {
    UUID alertId = createAlert("P-FALL");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    insertField(seed.draftId(), "focus", "낙상 후 관찰");
    Instant occurredAt = occurredAt(alertId);
    jdbcTemplate.update(
        "UPDATE capture SET captured_at = ? WHERE id = ?",
        Timestamp.from(occurredAt.minus(5, ChronoUnit.MINUTES)),
        seed.captureId());

    confirm(seed.draftId(), 0).andExpect(status().isOk());

    Timestamp confirmedAt =
        jdbcTemplate.queryForObject(
            "SELECT confirmed_at FROM alert WHERE id=?", Timestamp.class, alertId);
    assertThat(confirmedAt.toInstant()).isEqualTo(occurredAt);
  }

  /** 이상행동 경보에 붙은 후속 기록은 확정하지 않는다. 확정되면 그 경보 결과가 FALL 이 된다 */
  @Test
  void fallFollowupOnABehaviorAlertIsRejected() throws Exception {
    UUID alertId = createAlert(AlertType.BEHAVIOR, "P-FALL");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    insertField(seed.draftId(), "focus", "관찰");

    confirm(seed.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_NOT_FALL_TYPE"));
    assertThat(alertRow(alertId)).containsEntry("status", "OPEN");
    assertThat(alertRow(alertId).get("result")).isNull();
  }

  @Test
  void fallFollowupClosesConfirmedAlertAfterCommitWithResult() throws Exception {
    UUID alertId = confirmedAlert("P-FALL");
    Instant alertUpdatedBeforeClose = alertUpdatedAt(alertId);
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    insertField(seed.draftId(), "focus", "낙상 후 관찰");
    clearInvocations(realtimePublisher);

    confirm(seed.draftId(), 0).andExpect(status().isOk());

    Map<String, Object> alert = alertRow(alertId);
    assertThat(alert).containsEntry("status", "CLOSED").containsEntry("version", 2);
    assertThat(alert.get("closed_at")).isNotNull();
    assertThat(((Timestamp) alert.get("updated_at")).toInstant()).isAfter(alertUpdatedBeforeClose);
    verify(realtimePublisher, times(1))
        .broadcast(
            eq(WARD),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                payload ->
                    payload instanceof SafetyEventPayload event
                        && alertId.equals(event.id())
                        && "closed".equals(event.status())
                        && event.result() == ConfirmResult.FALL));
  }

  @Test
  void notFallAlertCannotBeConfirmedAsFallFollowup() throws Exception {
    UUID alertId = createAlert("P-NOT-FALL");
    alertService.confirm(alertId, ConfirmResult.NOT_FALL, staffId);
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-NOT-FALL", alertId, true);
    insertField(seed.draftId(), "focus", "오경보 후처리 시도");

    confirm(seed.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_NOT_FALL"));

    assertThat(draftRow(seed.draftId()))
        .containsEntry("status", "DRAFT")
        .containsEntry("version", 0);
    assertThat(alertRow(alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "NOT_FALL")
        .containsEntry("version", 1);
  }

  @Test
  void mismatchedPatientRollsBackDraftAndClosedMismatchStillRejected() throws Exception {
    UUID alertId = confirmedAlert("P-A");
    Seed mismatch = seed(TemplateType.FALL_FOLLOWUP, "P-B", alertId, true);
    insertField(mismatch.draftId(), "focus", "후처리");

    confirm(mismatch.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_PATIENT_MISMATCH"));
    assertThat(draftRow(mismatch.draftId()))
        .containsEntry("status", "DRAFT")
        .containsEntry("version", 0);
    assertThat(alertRow(alertId)).containsEntry("status", "CONFIRMED");

    jdbcTemplate.update(
        "UPDATE alert SET status='CLOSED', closed_at=now(), version=version+1 WHERE id=?", alertId);
    Seed closedMismatch = seed(TemplateType.FALL_FOLLOWUP, "P-B", alertId, true);
    insertField(closedMismatch.draftId(), "focus", "두 번째 후처리");
    confirm(closedMismatch.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_ALERT_PATIENT_MISMATCH"));
    assertThat(draftRow(closedMismatch.draftId())).containsEntry("status", "DRAFT");
  }

  @Test
  void writerRollsBackConfirmedDraftWhenAlertChangesAfterPrecheck() {
    UUID alertId = confirmedAlert("P-A");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-A", alertId, true);
    insertField(seed.draftId(), "focus", "사전 검사 뒤 변경");

    assertThat(alertService.find(alertId).orElseThrow().emrPatientId()).isEqualTo("P-A");
    jdbcTemplate.update(
        "UPDATE alert SET emr_patient_id='P-B', updated_at=now(), version=version+1 WHERE id=?",
        alertId);
    clearInvocations(realtimePublisher);

    assertThatThrownBy(() -> draftConfirmWriter.confirm(seed.draftId(), 0, staffId))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error ->
                assertThat(error.getErrorCode())
                    .isEqualTo(ErrorCode.CHARTING_ALERT_PATIENT_MISMATCH));
    assertThat(draftRow(seed.draftId()))
        .containsEntry("status", "DRAFT")
        .containsEntry("version", 0)
        .containsEntry("emr_patient_id", "P-A");
    verify(realtimePublisher, never())
        .broadcast(
            any(),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                payload ->
                    payload instanceof SafetyEventPayload event && alertId.equals(event.id())));
  }

  @Test
  void writerRollsBackDraftWhenAlertBecomesNotFallAfterPrecheck() {
    UUID alertId = confirmedAlert("P-A");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, "P-A", alertId, true);
    insertField(seed.draftId(), "focus", "사전 검사 뒤 오경보 변경");

    assertThat(alertService.find(alertId).orElseThrow().result()).isEqualTo(ConfirmResult.FALL);
    jdbcTemplate.update(
        "UPDATE alert SET status='CLOSED', result='NOT_FALL', closed_at=now(), updated_at=now(), version=version+1 WHERE id=?",
        alertId);

    assertThatThrownBy(() -> draftConfirmWriter.confirm(seed.draftId(), 0, staffId))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHARTING_ALERT_NOT_FALL));
    assertThat(draftRow(seed.draftId()))
        .containsEntry("status", "DRAFT")
        .containsEntry("version", 0);
  }

  @Test
  void sameAlertCanHaveTwoFollowupsButClosesAndAnnouncesOnce() throws Exception {
    UUID alertId = confirmedAlert("P-FALL");
    Seed first = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    Seed second = seed(TemplateType.FALL_FOLLOWUP, "P-FALL", alertId, true);
    insertField(first.draftId(), "focus", "첫 기록");
    insertField(second.draftId(), "focus", "둘째 기록");
    clearInvocations(realtimePublisher);

    confirm(first.draftId(), 0).andExpect(status().isOk());
    confirm(second.draftId(), 0).andExpect(status().isOk());

    verify(realtimePublisher, times(1))
        .broadcast(
            eq(WARD),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                payload ->
                    payload instanceof SafetyEventPayload event && alertId.equals(event.id())));
    assertThat(draftRow(first.draftId())).containsEntry("confirmed_by", staffId);
    assertThat(draftRow(second.draftId())).containsEntry("confirmed_by", staffId);
  }

  @Test
  void closedEventIsNotDeliveredWhenItsTransactionRollsBack() {
    UUID alertId = confirmedAlert("P-ROLLBACK");
    clearInvocations(realtimePublisher);

    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    status -> {
                      eventPublisher.publishEvent(new AlertClosedEvent(alertId));
                      throw new IllegalStateException("force rollback");
                    }))
        .isInstanceOf(IllegalStateException.class);

    verify(realtimePublisher, never())
        .broadcast(
            any(),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                payload ->
                    payload instanceof SafetyEventPayload event && alertId.equals(event.id())));
  }

  @Test
  void copiedIsAllowedOnlyFromSendFailedAndIsIdempotent() throws Exception {
    Seed failed = seed(TemplateType.ROUNDING, "P-330", null, true);
    setPostConfirmStatus(failed.draftId(), DraftStatus.SEND_FAILED);
    Instant updatedBeforeCopy = updatedAt(failed.draftId());
    postCopied(failed.draftId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COPIED"))
        .andExpect(jsonPath("$.copiedBy").value(staffId));
    Map<String, Object> first = draftRow(failed.draftId());
    assertThat(first).containsEntry("version", 2).containsEntry("copied_by", staffId);
    assertThat(first.get("copied_at")).isNotNull();
    assertThat(((Timestamp) first.get("updated_at")).toInstant()).isAfter(updatedBeforeCopy);
    postCopied(failed.draftId()).andExpect(status().isOk());
    assertThat(draftRow(failed.draftId()).get("version")).isEqualTo(first.get("version"));

    Seed sent = seed(TemplateType.ROUNDING, "P-330", null, true);
    setPostConfirmStatus(sent.draftId(), DraftStatus.SENT);
    postCopied(sent.draftId())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_ALREADY_SENT"));

    for (DraftStatus state :
        List.of(
            DraftStatus.DRAFT,
            DraftStatus.CONFIRMED,
            DraftStatus.SENDING,
            DraftStatus.SEND_UNKNOWN)) {
      Seed blocked = seed(TemplateType.ROUNDING, "P-330", null, true);
      if (state != DraftStatus.DRAFT) {
        setPostConfirmStatus(blocked.draftId(), state);
      }
      postCopied(blocked.draftId())
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_COPYABLE"));
    }
  }

  @Test
  void patientAssignmentAndConfirmationCannotBothWin() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING, "P-OLD", null, true);
    insertField(seed.draftId(), "focus", "동시성");
    given(emrPatientClient.find("P-NEW"))
        .willReturn(
            Optional.of(
                new EmrPatient(
                    "P-NEW",
                    WARD,
                    "새 환자",
                    LocalDate.of(1950, 1, 1),
                    "F",
                    "306호",
                    1,
                    false,
                    null,
                    LocalDate.of(2026, 11, 1),
                    EmrPatientStatus.ADMITTED,
                    Instant.now())));
    List<Integer> statuses =
        runTogether(
            List.of(
                () -> confirm(seed.draftId(), 0).andReturn().getResponse().getStatus(),
                () ->
                    mockMvc
                        .perform(
                            patch("/api/drafts/" + seed.draftId() + "/patient")
                                .header("Authorization", bearer(token))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"version\":0,\"patientId\":\"P-NEW\"}"))
                        .andReturn()
                        .getResponse()
                        .getStatus()));
    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    Map<String, Object> row = draftRow(seed.draftId());
    if (statuses.get(0) == 200) {
      assertThat(row)
          .containsEntry("confirmed_by", staffId)
          .containsEntry("emr_patient_id", "P-OLD")
          .containsEntry("version", 1);
    } else {
      assertThat(row)
          .containsEntry("status", "DRAFT")
          .containsEntry("emr_patient_id", "P-NEW")
          .containsEntry("version", 1);
    }
  }

  private org.springframework.test.web.servlet.ResultActions confirm(UUID draftId, int version)
      throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/confirm")
            .header("Authorization", bearer(token))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\":" + version + "}"));
  }

  private org.springframework.test.web.servlet.ResultActions postCopied(UUID draftId)
      throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/copied").header("Authorization", bearer(token)));
  }

  private Instant occurredAt(UUID alertId) {
    return jdbcTemplate
        .queryForObject("SELECT occurred_at FROM alert WHERE id=?", Timestamp.class, alertId)
        .toInstant();
  }

  private UUID confirmedAlert(String patientId) {
    UUID id = createAlert(patientId);
    alertService.confirm(id, ConfirmResult.FALL, staffId);
    return id;
  }

  private UUID createAlert(String patientId) {
    return createAlert(AlertType.FALL, patientId);
  }

  private UUID createAlert(AlertType type, String patientId) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                type,
                Source.AUTO,
                "patient-tag-330",
                patientId,
                WARD,
                "305호",
                2,
                true,
                "radar-330",
                Instant.now(),
                Map.of()))
        .alertId();
  }

  private Seed seed(TemplateType templateType, String patientId, UUID alertId, boolean matched) {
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
        "INSERT INTO capture (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at, alert_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
        captureId,
        staffId,
        UUID.randomUUID(),
        audioId,
        templateType.name(),
        Timestamp.from(Instant.now()),
        alertId);
    UUID draftId = UUID.randomUUID();
    if (matched) {
      jdbcTemplate.update(
          """
          INSERT INTO draft
              (id, capture_id, status, emr_patient_id, patient_match_status,
               patient_match_method, initial_match_status, initial_match_method,
               initial_emr_patient_id)
          VALUES (?, ?, 'DRAFT', ?, 'MATCHED', 'TAG_PROXIMITY',
                  'MATCHED', 'TAG_PROXIMITY', ?)
          """,
          draftId,
          captureId,
          patientId,
          patientId);
    } else {
      jdbcTemplate.update(
          "INSERT INTO draft (id, capture_id, status, patient_match_status, initial_match_status) VALUES (?, ?, 'DRAFT', 'REVIEW_REQUIRED', 'REVIEW_REQUIRED')",
          draftId,
          captureId);
    }
    return new Seed(captureId, draftId);
  }

  private void insertField(UUID draftId, String key, String value) {
    jdbcTemplate.update(
        "INSERT INTO draft_field (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source) SELECT ?, id, capture_id, ?, ?, 'LLM', ?, 'LLM' FROM draft WHERE id=?",
        UUID.randomUUID(),
        key,
        value,
        value,
        draftId);
  }

  /** 확정 뒤 상태를 직접 넣음. 전송 상태마다 V9 제약이 요구하는 칸도 채움 */
  private void setPostConfirmStatus(UUID draftId, DraftStatus status) {
    jdbcTemplate.update(
        """
        UPDATE draft
           SET status = ?, confirmed_at = now(), confirmed_by = ?,
               updated_at = now() - interval '1 minute', version = 1,
               sending_started_at = CASE WHEN ? = 'SENDING' THEN now() END,
               sent_at = CASE WHEN ? = 'SENT' THEN now() END,
               emr_record_id = CASE WHEN ? = 'SENT' THEN 'EMR-' || id END,
               send_error = CASE WHEN ? IN ('SEND_FAILED', 'SEND_UNKNOWN') THEN 'CONNECTION_REFUSED' END
         WHERE id = ?
        """,
        status.name(),
        staffId,
        status.name(),
        status.name(),
        status.name(),
        status.name(),
        draftId);
  }

  private Map<String, Object> draftRow(UUID draftId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, emr_patient_id, version, confirmed_at, confirmed_by, copied_at, copied_by, updated_at FROM draft WHERE id=?",
        draftId);
  }

  private Map<String, Object> alertRow(UUID alertId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, result, version, confirmed_by, closed_at, updated_at FROM alert WHERE id=?",
        alertId);
  }

  private Instant updatedAt(UUID draftId) {
    return jdbcTemplate
        .queryForObject("SELECT updated_at FROM draft WHERE id=?", Timestamp.class, draftId)
        .toInstant();
  }

  private Instant alertUpdatedAt(UUID alertId) {
    return jdbcTemplate
        .queryForObject("SELECT updated_at FROM alert WHERE id=?", Timestamp.class, alertId)
        .toInstant();
  }

  private String tokenOf(String id, String role) {
    return tokenService
        .issue(new NurseRef(id, "테스트 간호사", role, WARD, Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  private static <T> List<T> runTogether(List<Callable<T>> calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> call : calls) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(10, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  private record Seed(UUID captureId, UUID draftId) {}
}
