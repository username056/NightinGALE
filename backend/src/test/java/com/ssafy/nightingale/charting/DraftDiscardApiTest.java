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
import com.ssafy.nightingale.charting.dto.PendingChangedMessage;
import com.ssafy.nightingale.charting.service.DraftConfirmWriter;
import com.ssafy.nightingale.charting.service.DraftDiscardService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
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
  private static final String WARD = "ward-3";
  private static final String FIXTURE = "fixtures/capture-create-request.json";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TokenService tokenService;
  @Autowired private DraftDiscardService discardService;
  @Autowired private DraftConfirmWriter confirmWriter;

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
  void rejectsMissingStaleConfirmedAndFallDrafts() throws Exception {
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

    Seed fall = seed(TemplateType.FALL_FOLLOWUP);
    discard(fall.draftId(), 0)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_DISCARDABLE"));
  }

  @Test
  void secondDiscardIsNotFound() throws Exception {
    Seed seed = seed(TemplateType.ROUNDING);

    discard(seed.draftId(), 0).andExpect(status().isOk());
    discard(seed.draftId(), 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_DRAFT_NOT_FOUND"));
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
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at, ward_id)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        captureId,
        staffId,
        clientCaptureId,
        audioId,
        templateType.name(),
        Timestamp.from(Instant.now()),
        WARD);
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
