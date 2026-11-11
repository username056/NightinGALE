package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.dto.PendingChangedMessage;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.service.DraftConfirmWriter;
import com.ssafy.nightingale.charting.service.DraftDiscardService;
import com.ssafy.nightingale.charting.service.DraftGenerationWriter;
import com.ssafy.nightingale.charting.service.PatientMatch;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 확정 전 초안 폐기와 오프라인 접수 재전송 계약. */
class DraftDiscardApiTest extends AbstractIntegrationTest {

  private static final String STAFF_PREFIX = "T618-";
  private static final String EVENT_PREFIX = "T618-E-";
  private static final String WARD = "ward-3";
  private static final String FIXTURE = "fixtures/capture-create-request.json";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TokenService tokenService;
  @Autowired private DraftDiscardService discardService;
  @Autowired private DraftConfirmWriter confirmWriter;
  @Autowired private AlertService alertService;
  @Autowired private AudioAssetRepository audioAssetRepository;
  @Autowired private DraftGenerationWriter generationWriter;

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
  void cleanUp() throws InterruptedException {
    awaitEmrSendIdle();
    String drafts =
        "SELECT d.id FROM draft d JOIN capture c ON c.id=d.capture_id WHERE c.staff_id LIKE '"
            + STAFF_PREFIX
            + "%'";
    String captures = "SELECT id FROM capture WHERE staff_id LIKE '" + STAFF_PREFIX + "%'";
    jdbc.update(
        "DELETE FROM draft_field_evidence WHERE draft_field_id IN (SELECT id FROM draft_field WHERE draft_id IN ("
            + drafts
            + "))");
    jdbc.update("DELETE FROM draft_field WHERE draft_id IN (" + drafts + ")");
    jdbc.update("DELETE FROM draft WHERE id IN (" + drafts + ")");
    jdbc.update("DELETE FROM utterance WHERE capture_id IN (" + captures + ")");
    jdbc.update("DELETE FROM capture_candidate_tag WHERE capture_id IN (" + captures + ")");
    jdbc.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbc.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbc.update("DELETE FROM alert WHERE event_id LIKE ?", EVENT_PREFIX + "%");
  }

  @Test
  void discardsTheWholeDraftGraphAndLeavesAudioAudit() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);
    insertChildren(seed);
    clearInvocations(realtimePublisher);

    discard(seed.draftId(), 0)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").value(seed.draftId().toString()))
        .andExpect(jsonPath("$.discardedAt").exists());

    assertThat(count("draft_field_evidence", "draft_field_id", seed.fieldId())).isZero();
    assertThat(count("draft_field", "draft_id", seed.draftId())).isZero();
    assertThat(count("draft", "id", seed.draftId())).isZero();
    assertThat(count("utterance", "capture_id", seed.captureId())).isZero();
    assertThat(count("capture_candidate_tag", "capture_id", seed.captureId())).isZero();
    assertThat(count("capture", "id", seed.captureId())).isZero();
    Map<String, Object> audio =
        jdbc.queryForMap(
            "SELECT status, deleted_at, deleted_by, object_deleted_at FROM audio_asset WHERE id=?",
            seed.audioId());
    assertThat(audio)
        .containsEntry("status", "DELETED")
        .containsEntry("deleted_by", staffId)
        .containsEntry("object_deleted_at", null);
    assertThat(audio.get("deleted_at")).isNotNull();
    verify(realtimePublisher, timeout(2000))
        .broadcast(
            eq(WARD),
            eq(ChartingMessageTypes.PENDING_CHANGED),
            argThat(payload -> payload instanceof PendingChangedMessage));
  }

  @Test
  void offlineCaptureReplayAfterDiscardIsRejectedByDeletedAudio() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);
    ObjectNode request = captureRequest(seed.audioId(), seed.clientCaptureId());

    discard(seed.draftId(), 0).andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/captures")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(request)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_DELETED"));
    assertThat(count("capture", "id", seed.captureId())).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM capture WHERE staff_id=? AND client_capture_id=?",
                Integer.class,
                staffId,
                seed.clientCaptureId()))
        .isZero();
  }

  @Test
  void rejectsMissingStaleAndConfirmedDrafts() throws Exception {
    discard(UUID.randomUUID(), 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));

    Seed stale = seed(TemplateType.ROUNDING);
    discard(stale.draftId(), 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_VERSION_CONFLICT"));

    Seed confirmed = seed(TemplateType.ROUNDING);
    jdbc.update(
        "UPDATE draft SET status='CONFIRMED', confirmed_at=now(), confirmed_by=? WHERE id=?",
        staffId,
        confirmed.draftId());
    discard(confirmed.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_EDITABLE"));
  }

  @Test
  void secondDiscardIsNotFound() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);

    discard(seed.draftId(), 0).andExpect(status().isOk());
    discard(seed.draftId(), 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));
  }

  /** 폐기는 "이 초안이 쓸모없다"일 뿐 낙상 판정이 아니다. 경보는 그대로 두고 다음 구술이 다시 후속 기록으로 붙을 수 있다 */
  @Test
  void fallFollowupDiscardLeavesTheAlertUntouched() throws Exception {
    UUID alertId = createAlert("P-618");
    Map<String, Object> before =
        jdbc.queryForMap(
            "SELECT status, result, confirmed_by, version FROM alert WHERE id=?", alertId);
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, alertId);

    discard(seed.draftId(), 0).andExpect(status().isOk());

    assertThat(
            jdbc.queryForMap(
                "SELECT status, result, confirmed_by, version FROM alert WHERE id=?", alertId))
        .isEqualTo(before);
    assertThat(count("draft", "id", seed.draftId())).isZero();
    assertThat(count("capture", "id", seed.captureId())).isZero();
  }

  /** 앱이 업로드 뒤 녹음을 취소했거나 접수에 실패해 남은 음성은 보존 시간이 지나면 삭제 처리돼 객체 회수 대상이 된다 */
  @Test
  void unusedAudioOlderThanTheCutoffIsMarkedDeleted() {
    Timestamp twoDaysAgo = Timestamp.from(Instant.now().minus(Duration.ofDays(2)));
    UUID unused = insertAudio("READY");
    UUID pending = insertAudio("UPLOAD_PENDING");
    UUID recent = insertAudio("READY");
    Seed used = seed(TemplateType.ROUNDING);
    jdbc.update(
        "UPDATE audio_asset SET created_at = ? WHERE id IN (?, ?, ?)",
        twoDaysAgo,
        unused,
        pending,
        used.audioId());

    Instant now = Instant.now();
    audioAssetRepository.markUnusedDeleted(
        List.of(AudioAssetStatus.UPLOAD_PENDING, AudioAssetStatus.READY, AudioAssetStatus.FAILED),
        now.minus(Duration.ofHours(1)),
        now,
        AudioAssetStatus.DELETED,
        "system:unused-audio");

    assertThat(audioStatus(unused)).isEqualTo("DELETED");
    assertThat(audioStatus(pending)).isEqualTo("DELETED");
    assertThat(audioStatus(recent)).isEqualTo("READY");
    assertThat(audioStatus(used.audioId())).isEqualTo("READY");
    assertThat(
            jdbc.queryForObject(
                "SELECT deleted_by FROM audio_asset WHERE id=?", String.class, unused))
        .isEqualTo("system:unused-audio");
  }

  /** 낙상 아님 확인은 그 경보의 후속 초안과 아직 초안이 없는 후속 접수를 같은 트랜잭션에서 지운다. 경보 행(NOT_FALL)만 남고, 다른 기록은 그대로 */
  @Test
  void notFallConfirmationDiscardsTheAlertsFollowups() {
    UUID alertId = createAlert("P-618");
    Seed withDraft = seed(TemplateType.FALL_FOLLOWUP, alertId);
    Seed generating = seed(TemplateType.FALL_FOLLOWUP, alertId);
    jdbc.update("DELETE FROM draft WHERE id=?", generating.draftId());
    Seed rounding = seed(TemplateType.ROUNDING);

    alertService.confirm(alertId, ConfirmResult.NOT_FALL, staffId);

    assertThat(jdbc.queryForMap("SELECT status, result FROM alert WHERE id=?", alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "NOT_FALL");
    assertThat(count("draft", "id", withDraft.draftId())).isZero();
    assertThat(count("capture", "id", withDraft.captureId())).isZero();
    assertThat(count("capture", "id", generating.captureId())).isZero();
    assertThat(audioStatus(withDraft.audioId())).isEqualTo("DELETED");
    assertThat(audioStatus(generating.audioId())).isEqualTo("DELETED");
    assertThat(count("draft", "id", rounding.draftId())).isEqualTo(1);
  }

  /** AI 생성 중 경보가 낙상 아님으로 닫혔으면 초안을 만들지 않고 접수를 지운다 */
  @Test
  void generationForADismissedFollowupDiscardsTheCaptureInsteadOfSavingADraft() {
    UUID alertId = createAlert("P-618");
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, alertId);
    jdbc.update("DELETE FROM draft WHERE id=?", seed.draftId());
    // 경보만 닫힌 상태를 만든다(정리 리스너를 거치지 않음): 생성이 정리보다 늦게 저장하는 경우
    jdbc.update(
        "UPDATE alert SET status='CLOSED', result='NOT_FALL', confirmed_by=?, confirmed_at=now(),"
            + " closed_at=now() WHERE id=?",
        staffId,
        alertId);

    UUID draftId =
        generationWriter.save(
            seed.captureId(),
            new PatientMatch(
                PatientMatchStatus.MATCHED, "P-618", PatientMatchMethod.TAG_PROXIMITY, "자동 매칭"),
            FdarExtractionResult.empty(),
            List.of("focus", "data", "action", "response"),
            GenerationOutcome.SUCCEEDED);

    assertThat(draftId).isNull();
    assertThat(count("capture", "id", seed.captureId())).isZero();
    assertThat(audioStatus(seed.audioId())).isEqualTo("DELETED");
  }

  /** 경보가 이미 닫혔어도(다른 후속 기록 확정·오경보) 남은 후속 초안은 폐기할 수 있다 */
  @Test
  void fallFollowupOfAClosedAlertCanStillBeDiscarded() throws Exception {
    UUID alertId = createAlert("P-618");
    alertService.confirm(alertId, ConfirmResult.NOT_FALL, staffId);
    Seed seed = seed(TemplateType.FALL_FOLLOWUP, alertId);

    discard(seed.draftId(), 0).andExpect(status().isOk());

    assertThat(jdbc.queryForMap("SELECT status, result FROM alert WHERE id=?", alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "NOT_FALL");
    assertThat(count("draft", "id", seed.draftId())).isZero();
  }

  @Test
  void discardAndConfirmCannotBothWin() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);
    List<Outcome> outcomes =
        runTogether(
            List.of(
                () -> {
                  discardService.discard(seed.draftId(), 0, staffId);
                  return "discard";
                },
                () -> {
                  confirmWriter.confirm(seed.draftId(), 0, staffId);
                  return "confirm";
                }));

    assertThat(outcomes).filteredOn(outcome -> outcome.error() == null).hasSize(1);
    assertThat(outcomes)
        .filteredOn(outcome -> outcome.error() instanceof BusinessException)
        .hasSize(1);
    BusinessException loser =
        (BusinessException)
            outcomes.stream()
                .filter(outcome -> outcome.error() != null)
                .findFirst()
                .orElseThrow()
                .error();
    assertThat(loser.getErrorCode())
        .isIn(ErrorCode.CHARTING_DRAFT_NOT_FOUND, ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
  }

  @Test
  void enforcesNurseSecurityAndValidVersion() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);
    mockMvc
        .perform(
            post("/api/drafts/" + seed.draftId() + "/discard")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post("/api/drafts/" + seed.draftId() + "/discard")
                .header("Authorization", bearer(tokenOf(staffId, "HEAD_NURSE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0}"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            post("/api/drafts/" + seed.draftId() + "/discard")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":-1}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void openApiDocumentsDiscard() throws Exception {
    String path = "$.paths['/api/drafts/{draftId}/discard'].post";
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath(path + ".responses['200']").exists())
        .andExpect(jsonPath(path + ".responses['404']").exists())
        .andExpect(jsonPath(path + ".responses['409']").exists());
  }

  private ResultActions discard(UUID draftId, int version) throws Exception {
    return mockMvc.perform(
        post("/api/drafts/" + draftId + "/discard")
            .header("Authorization", bearer(nurseToken))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\":" + version + "}"));
  }

  private Seed seed(TemplateType templateType) {
    return seed(templateType, null);
  }

  private Seed seed(TemplateType templateType, UUID alertId) {
    UUID audioId = UUID.randomUUID();
    UUID clientCaptureId = UUID.randomUUID();
    jdbc.update(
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
    jdbc.update(
        """
        INSERT INTO capture
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at, ward_id, alert_id)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        captureId,
        staffId,
        clientCaptureId,
        audioId,
        templateType.name(),
        Timestamp.from(Instant.now()),
        WARD,
        alertId);
    UUID draftId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id, patient_match_status,
             patient_match_method, initial_match_status, initial_match_method,
             initial_emr_patient_id)
        VALUES (?, ?, 'DRAFT', 'P-618', 'MATCHED', 'TAG_PROXIMITY',
                'MATCHED', 'TAG_PROXIMITY', 'P-618')
        """,
        draftId,
        captureId);
    return new Seed(audioId, captureId, clientCaptureId, draftId, null, null);
  }

  private UUID createAlert(String patientId) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                AlertType.FALL,
                Source.AUTO,
                "patient-tag-618",
                patientId,
                WARD,
                "305호",
                2,
                true,
                "radar-618",
                Instant.now(),
                Map.of()))
        .alertId();
  }

  private void insertChildren(Seed seed) {
    jdbc.update(
        "INSERT INTO capture_candidate_tag (capture_id, candidate_order, tag_id) VALUES (?, 1, 'patient-tag-618')",
        seed.captureId());
    UUID utteranceId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO utterance
            (id, capture_id, sequence, speaker_label, speaker, text, start_ms, end_ms)
        VALUES (?, ?, 1, 'SPEAKER_1', 'NURSE', '테스트 발화', 0, 1000)
        """,
        utteranceId,
        seed.captureId());
    UUID fieldId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        VALUES (?, ?, ?, 'focus', '관찰', 'NURSE_EDIT', '관찰', 'FALLBACK')
        """,
        fieldId,
        seed.draftId(),
        seed.captureId());
    jdbc.update(
        """
        INSERT INTO draft_field_evidence
            (draft_field_id, capture_id, utterance_id, start_ms, end_ms)
        VALUES (?, ?, ?, 0, 1000)
        """,
        fieldId,
        seed.captureId(),
        utteranceId);
    seed.fieldId = fieldId;
    seed.utteranceId = utteranceId;
  }

  private UUID insertAudio(String status) {
    UUID audioId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes,
             duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, ?,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', ?)
        """,
        audioId,
        staffId,
        UUID.randomUUID(),
        "recordings/" + audioId + ".m4a",
        "READY".equals(status) ? 15000 : null,
        status);
    return audioId;
  }

  private String audioStatus(UUID audioId) {
    return jdbc.queryForObject("SELECT status FROM audio_asset WHERE id=?", String.class, audioId);
  }

  private int count(String table, String column, UUID id) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE " + column + "=?", Integer.class, id);
  }

  private static ObjectNode captureRequest(UUID audioId, UUID clientCaptureId) throws Exception {
    String fixture = new ClassPathResource(FIXTURE).getContentAsString(StandardCharsets.UTF_8);
    ObjectNode body = (ObjectNode) JSON.readTree(fixture);
    body.put("clientCaptureId", clientCaptureId.toString());
    body.putObject("audio").put("audioAssetId", audioId.toString());
    return body;
  }

  private String tokenOf(String staff, String role) {
    return tokenService
        .issue(new NurseRef(staff, "테스트 간호사", role, WARD, Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  private static List<Outcome> runTogether(List<Callable<String>> calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    try {
      List<Future<String>> futures = new ArrayList<>();
      for (Callable<String> call : calls) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<Outcome> outcomes = new ArrayList<>();
      for (Future<String> future : futures) {
        try {
          outcomes.add(new Outcome(future.get(), null));
        } catch (java.util.concurrent.ExecutionException e) {
          outcomes.add(new Outcome(null, e.getCause()));
        }
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }

  private static final class Seed {
    private final UUID audioId;
    private final UUID captureId;
    private final UUID clientCaptureId;
    private final UUID draftId;
    private UUID fieldId;
    private UUID utteranceId;

    private Seed(
        UUID audioId,
        UUID captureId,
        UUID clientCaptureId,
        UUID draftId,
        UUID fieldId,
        UUID utteranceId) {
      this.audioId = audioId;
      this.captureId = captureId;
      this.clientCaptureId = clientCaptureId;
      this.draftId = draftId;
      this.fieldId = fieldId;
      this.utteranceId = utteranceId;
    }

    UUID audioId() {
      return audioId;
    }

    UUID captureId() {
      return captureId;
    }

    UUID clientCaptureId() {
      return clientCaptureId;
    }

    UUID draftId() {
      return draftId;
    }

    UUID fieldId() {
      return fieldId;
    }
  }

  private record Outcome(String winner, Throwable error) {}
}
