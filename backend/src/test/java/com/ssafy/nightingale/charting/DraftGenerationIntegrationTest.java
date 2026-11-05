package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.charting.ai.ConversationLine;
import com.ssafy.nightingale.charting.ai.FdarExtractionException;
import com.ssafy.nightingale.charting.ai.FdarExtractionFailure;
import com.ssafy.nightingale.charting.ai.FdarModelClient;
import com.ssafy.nightingale.charting.ai.FdarModelOutput;
import com.ssafy.nightingale.charting.service.DraftGenerationService;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** #322·#319·#320: 접수 한 건 → DB 초안. GMS·EMR 은 가짜, 저장·제약은 실제 PostgreSQL */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DraftGenerationIntegrationTest {

  private static final String STAFF_PREFIX = "T320-";
  private static final String TAG_PREFIX = "T320-tag-";
  private static final Instant CAPTURED_AT = Instant.parse("2026-11-05T01:00:00Z");
  private static final String PATIENT_NAME = "김영희";
  private static final String OTHER_PATIENT_NAME = "박순자";

  @Autowired private DraftGenerationService generationService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private WebApplicationContext context;
  @Autowired private TokenService tokenService;
  @MockitoBean private FdarModelClient modelClient;
  @MockitoBean private EmrPatientClient emrPatientClient;

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM draft_field_evidence WHERE capture_id IN (SELECT id FROM capture WHERE"
            + " staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft_field WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE"
            + " ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM utterance WHERE capture_id IN (SELECT id FROM capture WHERE staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM capture_candidate_tag WHERE capture_id IN (SELECT id FROM capture WHERE"
            + " staff_id LIKE ?)",
        STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM patient_link WHERE device_id IN (SELECT id FROM device WHERE code LIKE ?)",
        TAG_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM device WHERE code LIKE ?", TAG_PREFIX + "%");
  }

  @Test
  void matchedCaptureBecomesADraftWithValidatedFieldsAndEvidence() {
    String patientId = "P320-" + UUID.randomUUID();
    givenEmrPatient(patientId);
    UUID captureId = seedCapture();
    insertCandidate(captureId, 1, linkedTag(patientId));
    UUID u1 =
        insertUtterance(
            captureId,
            1,
            "NURSE",
            PATIENT_NAME + "님 어디가 불편하세요? 옆 " + OTHER_PATIENT_NAME + "님도요?",
            0,
            2000);
    UUID u2 = insertUtterance(captureId, 2, "PATIENT", "아침부터 머리가 아파요.", 2100, 5000);
    insertUtterance(captureId, 3, "NURSE", "진통제 투여했어요.", 5200, 7000);
    given(modelClient.generate(anyList()))
        .willReturn(
            output(
                Map.of(
                    "focus", field("두통", "u2"),
                    "data", field("아침부터 두통 호소함.", "u2", "u1"),
                    "action", field("진통제 투여함.", "u9"))));

    Optional<UUID> draftId = generationService.generate(captureId);

    assertThat(draftId).isPresent();
    Map<String, Object> draft =
        jdbcTemplate.queryForMap("SELECT * FROM draft WHERE id = ?", draftId.get());
    assertThat(draft)
        .containsEntry("status", "DRAFT")
        .containsEntry("patient_match_status", "MATCHED")
        .containsEntry("patient_match_method", "TAG_PROXIMITY")
        .containsEntry("emr_patient_id", patientId)
        .containsEntry("initial_emr_patient_id", patientId);

    Map<String, Map<String, Object>> fields = fieldsOf(draftId.get());
    assertThat(fields).containsOnlyKeys("focus", "data", "action", "response");
    assertThat(fields.get("data"))
        .containsEntry("value", "아침부터 두통 호소함.")
        .containsEntry("initial_value", "아침부터 두통 호소함.")
        .containsEntry("source", "LLM");
    assertThat(fields.get("action").get("value")).isNull();
    assertThat(fields.get("response").get("value")).isNull();

    List<Map<String, Object>> evidence =
        jdbcTemplate.queryForList(
            "SELECT utterance_id, start_ms, end_ms FROM draft_field_evidence"
                + " WHERE draft_field_id = ? ORDER BY start_ms",
            fields.get("data").get("id"));
    assertThat(evidence)
        .extracting(row -> row.get("utterance_id"), row -> row.get("start_ms"))
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(u1, 0L),
            org.assertj.core.groups.Tuple.tuple(u2, 2100L));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ConversationLine>> sent = ArgumentCaptor.forClass(List.class);
    verify(modelClient).generate(sent.capture());
    assertThat(sent.getValue())
        .extracting(ConversationLine::text)
        .first()
        .isEqualTo("[PATIENT]님 어디가 불편하세요? 옆 [OTHER_PATIENT]님도요?");
  }

  /**
   * #595 연결: 실제 생성 결과를 앱 경로로 찾음
   *
   * <ul>
   *   <li>생성 전 Capture 조회 → draftId null
   *   <li>생성 후 Capture 조회 → 생성된 draftId, 그 ID 로 상세 조회
   *   <li>환자별 목록(서울 날짜)에도 같은 초안
   * </ul>
   */
  @Test
  void generatedDraftIsFoundByCaptureThenOpensInReviewAndPatientList() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String nurse =
        "Bearer "
            + tokenService
                .issue(
                    new NurseRef(STAFF_PREFIX + "nurse", "테스트 간호사", "NURSE", "W320", Shift.DAY),
                    Instant.now())
                .value();
    String patientId = "P320-" + UUID.randomUUID();
    givenEmrPatient(patientId);
    UUID captureId = seedCapture();
    insertCandidate(captureId, 1, linkedTag(patientId));
    insertUtterance(captureId, 1, "PATIENT", "아침부터 머리가 아파요.", 0, 3000);
    given(modelClient.generate(anyList())).willReturn(output(Map.of("focus", field("두통", "u1"))));

    mockMvc
        .perform(get("/api/captures/" + captureId + "/draft").header("Authorization", nurse))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").value((Object) null));

    UUID draftId = generationService.generate(captureId).orElseThrow();

    mockMvc
        .perform(get("/api/captures/" + captureId + "/draft").header("Authorization", nurse))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").value(draftId.toString()));
    mockMvc
        .perform(get("/api/drafts/" + draftId).header("Authorization", nurse))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.captureId").value(captureId.toString()))
        .andExpect(jsonPath("$.fields[0].fieldKey").value("focus"))
        .andExpect(jsonPath("$.fields[0].value").value("두통"));
    // CAPTURED_AT 2026-11-05T01:00Z = 서울 11-05 10:00
    mockMvc
        .perform(
            get("/api/drafts")
                .param("emrPatientId", patientId)
                .param("date", "2026-11-05")
                .header("Authorization", nurse))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].draftId").value(draftId.toString()))
        .andExpect(jsonPath("$[0].fields[0].value").value("두통"));
  }

  @Test
  void captureWithoutPatientTagIsSavedForReviewWithoutCallingTheModel() {
    UUID captureId = seedCapture();
    insertUtterance(captureId, 1, "PATIENT", "머리가 아파요.", 0, 2000);

    Optional<UUID> draftId = generationService.generate(captureId);

    assertThat(draftId).isPresent();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT patient_match_status FROM draft WHERE id = ?", String.class, draftId.get()))
        .isEqualTo("REVIEW_REQUIRED");
    assertThat(fieldsOf(draftId.get()).values()).allMatch(row -> row.get("value") == null);
    verify(modelClient, never()).generate(anyList());
  }

  @Test
  void modelFailureKeepsTheMatchAndLeavesEveryFieldEmpty() {
    String patientId = "P320-" + UUID.randomUUID();
    givenEmrPatient(patientId);
    UUID captureId = seedCapture();
    insertCandidate(captureId, 1, linkedTag(patientId));
    insertUtterance(captureId, 1, "PATIENT", "머리가 아파요.", 0, 2000);
    given(modelClient.generate(anyList()))
        .willThrow(new FdarExtractionException(FdarExtractionFailure.TIMEOUT));

    UUID draftId = generationService.generate(captureId).orElseThrow();

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT emr_patient_id FROM draft WHERE id = ?", String.class, draftId))
        .isEqualTo(patientId);
    assertThat(fieldsOf(draftId).values()).allMatch(row -> row.get("value") == null);
  }

  @Test
  void secondGenerationForTheSameCaptureDoesNothing() {
    UUID captureId = seedCapture();
    insertUtterance(captureId, 1, "PATIENT", "머리가 아파요.", 0, 2000);

    assertThat(generationService.generate(captureId)).isPresent();
    assertThat(generationService.generate(captureId)).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM draft WHERE capture_id = ?", Integer.class, captureId))
        .isEqualTo(1);
  }

  private void givenEmrPatient(String patientId) {
    EmrPatient patient =
        new EmrPatient(
            patientId,
            "W320",
            PATIENT_NAME,
            LocalDate.of(1940, 1, 1),
            "F",
            "301",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.parse("2026-11-01T00:00:00Z"));
    EmrPatient neighbor =
        new EmrPatient(
            "P320-other-" + UUID.randomUUID(),
            "W320",
            OTHER_PATIENT_NAME,
            LocalDate.of(1938, 1, 1),
            "F",
            "301",
            2,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.parse("2026-11-01T00:00:00Z"));
    given(emrPatientClient.find(patientId)).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted("W320")).willReturn(List.of(patient, neighbor));
  }

  private Map<String, Map<String, Object>> fieldsOf(UUID draftId) {
    Map<String, Map<String, Object>> byKey = new HashMap<>();
    for (Map<String, Object> row :
        jdbcTemplate.queryForList("SELECT * FROM draft_field WHERE draft_id = ?", draftId)) {
      byKey.put((String) row.get("field_key"), row);
    }
    return byKey;
  }

  private UUID seedCapture() {
    String owner = STAFF_PREFIX + UUID.randomUUID();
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
    return captureId;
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

  private void insertCandidate(UUID captureId, int order, String tagId) {
    jdbcTemplate.update(
        "INSERT INTO capture_candidate_tag (id, capture_id, candidate_order, tag_id) VALUES (?, ?,"
            + " ?, ?)",
        UUID.randomUUID(),
        captureId,
        order,
        tagId);
  }

  private UUID insertUtterance(
      UUID captureId, int sequence, String speaker, String text, long startMs, long endMs) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO utterance
            (id, capture_id, sequence, speaker_label, speaker, text, start_ms, end_ms, confidence)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0.9)
        """,
        id,
        captureId,
        sequence,
        "SPEAKER_" + sequence,
        speaker,
        text,
        startMs,
        endMs);
    return id;
  }

  private static FdarModelOutput output(Map<String, FdarModelOutput.Field> given) {
    Map<String, FdarModelOutput.Field> fields = new HashMap<>();
    for (String key : List.of("focus", "data", "action", "response")) {
      fields.put(key, given.getOrDefault(key, new FdarModelOutput.Field(null, List.of())));
    }
    return new FdarModelOutput(fields);
  }

  private static FdarModelOutput.Field field(String value, String... refs) {
    return new FdarModelOutput.Field(value, List.of(refs));
  }
}
