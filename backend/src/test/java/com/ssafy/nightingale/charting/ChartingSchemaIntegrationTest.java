package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 차팅 v3 Flyway 스키마와 JPA 매핑, DB 제약조건을 실제 PostgreSQL에서 검증한다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ChartingSchemaIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private AudioAssetRepository audioAssetRepository;
  @Autowired private CaptureRepository captureRepository;
  @Autowired private CaptureCandidateTagRepository candidateTagRepository;
  @Autowired private UtteranceRepository utteranceRepository;
  @Autowired private DraftRepository draftRepository;
  @Autowired private DraftFieldRepository draftFieldRepository;
  @Autowired private DraftFieldEvidenceRepository evidenceRepository;

  @Test
  void jpaMappingsPersistAndReadAChartingAggregate() {
    UUID clientUploadId = UUID.randomUUID();
    AudioAsset audio =
        audioAssetRepository.saveAndFlush(
            AudioAsset.pending(
                "N-001",
                clientUploadId,
                "recordings/" + clientUploadId + ".m4a",
                "audio/mp4",
                1024,
                "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU="));
    Capture capture =
        captureRepository.saveAndFlush(
            Capture.record(
                "N-001",
                UUID.randomUUID(),
                audio.getId(),
                TemplateType.ROUNDING,
                Instant.now(),
                null));
    candidateTagRepository.saveAndFlush(
        CaptureCandidateTag.candidate(capture.getId(), 1, "patient-tag-01"));
    Utterance utterance =
        utteranceRepository.saveAndFlush(
            Utterance.transcribed(
                capture.getId(), 1, "SPEAKER_1", Speaker.PATIENT, "오른쪽 무릎이 아파요.", 100, 1300, 0.94));
    Draft draft =
        draftRepository.saveAndFlush(
            Draft.matched(capture.getId(), "P-0001", PatientMatchMethod.TAG_PROXIMITY, null));
    DraftField field =
        draftFieldRepository.saveAndFlush(
            DraftField.valued(draft, "data", "우측 무릎 통증 호소함", FieldSource.LLM));
    evidenceRepository.saveAndFlush(DraftFieldEvidence.link(field, utterance, 100, 1300));

    // 1차 캐시에 남은 인스턴스가 아니라 DB에서 다시 읽은 값으로 컬럼 매핑을 확인한다.
    entityManager.clear();

    AudioAsset foundAudio =
        audioAssetRepository
            .findByOwnerStaffIdAndClientUploadId("N-001", clientUploadId)
            .orElseThrow();
    assertThat(foundAudio).isNotSameAs(audio);
    assertThat(foundAudio.getId()).isEqualTo(audio.getId());
    assertThat(foundAudio.getObjectKey()).isEqualTo("recordings/" + clientUploadId + ".m4a");
    assertThat(foundAudio.getMimeType()).isEqualTo("audio/mp4");
    assertThat(foundAudio.getSizeBytes()).isEqualTo(1024);
    assertThat(foundAudio.getStatus()).isEqualTo(AudioAssetStatus.UPLOAD_PENDING);
    assertThat(foundAudio.getCreatedAt()).isNotNull();
    assertThat(foundAudio.getUpdatedAt()).isNotNull();

    Capture foundCapture = captureRepository.findById(capture.getId()).orElseThrow();
    assertThat(foundCapture.getStaffId()).isEqualTo("N-001");
    assertThat(foundCapture.getAudioAssetId()).isEqualTo(audio.getId());
    assertThat(foundCapture.getTemplateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(foundCapture.getCapturedAt()).isNotNull();
    assertThat(foundCapture.getAlertId()).isNull();

    assertThat(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId()))
        .extracting(CaptureCandidateTag::getCandidateOrder, CaptureCandidateTag::getTagId)
        .containsExactly(tuple(1, "patient-tag-01"));

    assertThat(utteranceRepository.findByCaptureIdOrderBySequence(capture.getId()))
        .singleElement()
        .satisfies(
            u -> {
              assertThat(u.getSequence()).isEqualTo(1);
              assertThat(u.getSpeakerLabel()).isEqualTo("SPEAKER_1");
              assertThat(u.getSpeaker()).isEqualTo(Speaker.PATIENT);
              assertThat(u.getText()).isEqualTo("오른쪽 무릎이 아파요.");
              assertThat(u.getStartMs()).isEqualTo(100);
              assertThat(u.getEndMs()).isEqualTo(1300);
              assertThat(u.getConfidence()).isEqualTo(0.94);
            });

    Draft foundDraft = draftRepository.findByCaptureId(capture.getId()).orElseThrow();
    assertThat(foundDraft.getId()).isEqualTo(draft.getId());
    assertThat(foundDraft.getStatus()).isEqualTo(DraftStatus.DRAFT);
    assertThat(foundDraft.getEmrPatientId()).isEqualTo("P-0001");
    assertThat(foundDraft.getPatientMatchStatus()).isEqualTo(PatientMatchStatus.MATCHED);
    assertThat(foundDraft.getPatientMatchMethod()).isEqualTo(PatientMatchMethod.TAG_PROXIMITY);
    assertThat(foundDraft.getVersion()).isZero();
    assertThat(foundDraft.getInitialMatchStatus()).isEqualTo(PatientMatchStatus.MATCHED);
    assertThat(foundDraft.getInitialMatchMethod()).isEqualTo(PatientMatchMethod.TAG_PROXIMITY);
    assertThat(foundDraft.getInitialEmrPatientId()).isEqualTo("P-0001");

    assertThat(draftFieldRepository.findByDraftId(draft.getId()))
        .singleElement()
        .satisfies(
            f -> {
              assertThat(f.getId()).isEqualTo(field.getId());
              assertThat(f.getCaptureId()).isEqualTo(capture.getId());
              assertThat(f.getFieldKey()).isEqualTo("data");
              assertThat(f.getValue()).isEqualTo("우측 무릎 통증 호소함");
              assertThat(f.getSource()).isEqualTo(FieldSource.LLM);
              assertThat(f.getInitialValue()).isEqualTo("우측 무릎 통증 호소함");
              assertThat(f.getInitialSource()).isEqualTo(FieldSource.LLM);
            });

    assertThat(evidenceRepository.findByDraftFieldId(field.getId()))
        .singleElement()
        .satisfies(
            e -> {
              assertThat(e.getCaptureId()).isEqualTo(capture.getId());
              assertThat(e.getUtteranceId()).isEqualTo(utterance.getId());
              assertThat(e.getStartMs()).isEqualTo(100);
              assertThat(e.getEndMs()).isEqualTo(1300);
            });
  }

  @Test
  void duplicateClientUploadIdForTheSameStaffIsRejected() {
    UUID clientUploadId = UUID.randomUUID();
    insertReadyAudio("N-001", clientUploadId);

    assertThatThrownBy(() -> insertReadyAudio("N-001", clientUploadId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  /** 업로드 URL 서명에 체크섬이 들어가 필수(V7, S15P31C101-541) */
  @Test
  void audioWithoutChecksumIsRejected() {
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO audio_asset
                        (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes, status)
                    VALUES (gen_random_uuid(), 'N-001', gen_random_uuid(), ?, 'audio/mp4', 1024,
                            'UPLOAD_PENDING')
                    """,
                    "recordings/" + UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void sameClientUploadIdForDifferentStaffIsAccepted() {
    UUID clientUploadId = UUID.randomUUID();
    insertReadyAudio("N-001", clientUploadId);
    insertReadyAudio("N-002", clientUploadId);

    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audio_asset WHERE client_upload_id = ?",
            Integer.class,
            clientUploadId);
    assertThat(count).isEqualTo(2);
  }

  @Test
  void duplicateClientCaptureIdForTheSameStaffIsRejected() {
    UUID clientCaptureId = UUID.randomUUID();
    insertCapture("N-001", clientCaptureId, insertReadyAudio("N-001", UUID.randomUUID()));

    UUID secondAudio = insertReadyAudio("N-001", UUID.randomUUID());
    assertThatThrownBy(() -> insertCapture("N-001", clientCaptureId, secondAudio))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void duplicateUtteranceSequenceInsideACaptureIsRejected() {
    UUID captureId = readyCapture();
    insertUtterance(captureId, 1, 0, 1000, 0.94);

    assertThatThrownBy(() -> insertUtterance(captureId, 1, 1000, 2000, 0.91))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void invalidUtteranceRangeIsRejected() {
    UUID firstCapture = readyCapture();
    assertThatThrownBy(() -> insertUtterance(firstCapture, 1, 2000, 1000, 0.8))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void invalidUtteranceConfidenceIsRejected() {
    UUID captureId = readyCapture();

    assertThatThrownBy(() -> insertUtterance(captureId, 1, 0, 1000, 1.01))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void matchedDraftRequiresPatientAndMethod() {
    UUID captureId = readyCapture();

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO draft
                        (id, capture_id, status, emr_patient_id,
                         patient_match_status, patient_match_method, initial_match_status)
                    VALUES (?, ?, 'DRAFT', NULL, 'MATCHED', NULL, 'REVIEW_REQUIRED')
                    """,
                    UUID.randomUUID(),
                    captureId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void reviewRequiredDraftCannotCarryAResolvedPatient() {
    UUID captureId = readyCapture();

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO draft
                        (id, capture_id, status, emr_patient_id,
                         patient_match_status, patient_match_method, initial_match_status)
                    VALUES (?, ?, 'DRAFT', 'P-0001', 'REVIEW_REQUIRED', NULL, 'REVIEW_REQUIRED')
                    """,
                    UUID.randomUUID(),
                    captureId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void captureCannotUseAnotherStaffsAudio() {
    UUID otherStaffAudio = insertReadyAudio("N-002", UUID.randomUUID());

    assertThatThrownBy(() -> insertCapture("N-001", UUID.randomUUID(), otherStaffAudio))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void reviewRequiredDraftCannotBeConfirmed() {
    UUID draftId = insertReviewRequiredDraft(readyCapture());

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    UPDATE draft
                       SET status = 'CONFIRMED', confirmed_at = now(), confirmed_by = 'N-001'
                     WHERE id = ?
                    """,
                    draftId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void confirmedDraftRequiresConfirmAudit() {
    UUID draftId = insertMatchedDraft(readyCapture());

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE draft SET status = 'CONFIRMED', confirmed_at = now() WHERE id = ?",
                    draftId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void copiedDraftRequiresCopyAudit() {
    UUID draftId = insertMatchedDraft(readyCapture());
    jdbcTemplate.update(
        """
        UPDATE draft
           SET status = 'CONFIRMED', confirmed_at = now(), confirmed_by = 'N-001'
         WHERE id = ?
        """,
        draftId);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE draft SET status = 'COPIED', copied_at = now() WHERE id = ?", draftId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void evidenceCannotReferenceAnUnknownUtterance() {
    UUID captureId = readyCapture();
    UUID draftId = insertMatchedDraft(captureId);
    UUID fieldId = insertDraftField(draftId, "data", "통증 호소함");

    assertThatThrownBy(() -> insertEvidence(fieldId, captureId, UUID.randomUUID(), 100, 900))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  // 같은 간호사가 김OO(첫 접수) 다음 박OO(두 번째 접수)를 라운딩한 상황.
  // 김OO 초안 필드의 근거로 박OO 대화의 발화를 거는 것을 막는다.
  @Test
  void evidenceCannotUseAnotherCapturesUtteranceUnderTheFieldsCapture() {
    UUID firstCapture = readyCapture();
    UUID secondCapture = readyCapture();
    UUID fieldId = insertDraftField(insertMatchedDraft(firstCapture), "data", "통증 호소함");
    UUID otherUtterance = insertUtterance(secondCapture, 1, 0, 1000, 0.9);

    // capture_id를 필드 쪽에 맞추면 발화 복합 FK에서 막힌다
    assertThatThrownBy(() -> insertEvidence(fieldId, firstCapture, otherUtterance, 0, 1000))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void evidenceCannotUseAnotherCapturesUtteranceUnderTheUtterancesCapture() {
    UUID firstCapture = readyCapture();
    UUID secondCapture = readyCapture();
    UUID fieldId = insertDraftField(insertMatchedDraft(firstCapture), "data", "통증 호소함");
    UUID otherUtterance = insertUtterance(secondCapture, 1, 0, 1000, 0.9);

    // capture_id를 발화 쪽에 맞추면 필드 복합 FK에서 막힌다
    assertThatThrownBy(() -> insertEvidence(fieldId, secondCapture, otherUtterance, 0, 1000))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void draftFieldCannotClaimAnotherCapture() {
    UUID draftId = insertMatchedDraft(readyCapture());
    UUID otherCapture = readyCapture();

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO draft_field (id, draft_id, capture_id, field_key)
                    VALUES (?, ?, ?, 'data')
                    """,
                    UUID.randomUUID(),
                    draftId,
                    otherCapture))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void linkRejectsAnUtteranceFromAnotherCapture() {
    DraftField field = savedField(readyCapture());
    Utterance other = savedUtterance(readyCapture(), 0, 1000);

    assertThatThrownBy(() -> DraftFieldEvidence.link(field, other, 0, 1000))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void linkRejectsARangeOutsideTheUtterance() {
    UUID captureId = readyCapture();
    DraftField field = savedField(captureId);
    Utterance utterance = savedUtterance(captureId, 1000, 2000);

    assertThatThrownBy(() -> DraftFieldEvidence.link(field, utterance, 900, 1500))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> DraftFieldEvidence.link(field, utterance, 1500, 2100))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(DraftFieldEvidence.link(field, utterance, 1000, 2000).getCaptureId())
        .isEqualTo(captureId);
  }

  @Test
  void draftFieldsRemainAfterConfirmAndCopy() {
    UUID draftId = insertMatchedDraft(readyCapture());
    insertDraftField(draftId, "focus", "통증");
    insertDraftField(draftId, "data", "우측 무릎 통증 호소함");

    jdbcTemplate.update(
        """
        UPDATE draft
           SET status = 'CONFIRMED', confirmed_at = now(), confirmed_by = 'N-001', version = version + 1
         WHERE id = ?
        """,
        draftId);
    jdbcTemplate.update(
        """
        UPDATE draft
           SET status = 'COPIED', copied_at = now(), copied_by = 'N-001', version = version + 1
         WHERE id = ?
        """,
        draftId);

    String status =
        jdbcTemplate.queryForObject("SELECT status FROM draft WHERE id = ?", String.class, draftId);
    Integer fields =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM draft_field WHERE draft_id = ?", Integer.class, draftId);
    assertThat(status).isEqualTo("COPIED");
    assertThat(fields).isEqualTo(2);
  }

  @Test
  void correctedPatientKeepsTheInitialAutoMatch() {
    UUID draftId = insertMatchedDraft(readyCapture());

    // 자동 매칭(P-0001)이 틀려 간호사가 P-0002로 교정한 상황
    jdbcTemplate.update(
        """
        UPDATE draft
           SET emr_patient_id = 'P-0002', patient_match_method = 'MANUAL', version = version + 1
         WHERE id = ?
        """,
        draftId);

    var row =
        jdbcTemplate.queryForMap(
            """
            SELECT emr_patient_id, patient_match_method,
                   initial_emr_patient_id, initial_match_method, initial_match_status
              FROM draft WHERE id = ?
            """,
            draftId);
    assertThat(row)
        .containsEntry("emr_patient_id", "P-0002")
        .containsEntry("patient_match_method", "MANUAL")
        .containsEntry("initial_emr_patient_id", "P-0001")
        .containsEntry("initial_match_method", "TAG_PROXIMITY")
        .containsEntry("initial_match_status", "MATCHED");
  }

  @Test
  void initialMatchCannotBeManual() {
    UUID captureId = readyCapture();

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO draft
                        (id, capture_id, status, emr_patient_id,
                         patient_match_status, patient_match_method,
                         initial_match_status, initial_match_method, initial_emr_patient_id)
                    VALUES (?, ?, 'DRAFT', 'P-0001', 'MATCHED', 'MANUAL',
                            'MATCHED', 'MANUAL', 'P-0001')
                    """,
                    UUID.randomUUID(),
                    captureId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void initialFieldSourceCannotBeNurseEdit() {
    UUID draftId = insertMatchedDraft(readyCapture());

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO draft_field
                        (id, draft_id, capture_id, field_key, value, source,
                         initial_value, initial_source)
                    SELECT ?, id, capture_id, 'data', '통증', 'NURSE_EDIT', '통증', 'NURSE_EDIT'
                      FROM draft WHERE id = ?
                    """,
                    UUID.randomUUID(),
                    draftId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void editRateComparesCurrentValueWithInitialValue() {
    UUID draftId = insertMatchedDraft(readyCapture());
    insertDraftField(draftId, "focus", "통증");
    UUID data = insertDraftField(draftId, "data", "우측 무릎 통증 호소함");

    // 간호사가 data 필드만 고친다
    jdbcTemplate.update(
        "UPDATE draft_field SET value = ?, source = 'NURSE_EDIT' WHERE id = ?",
        "우측 무릎 통증 호소함, 부종 없음",
        data);

    Integer edited =
        jdbcTemplate.queryForObject(
            """
            SELECT count(*) FROM draft_field
             WHERE draft_id = ? AND value IS DISTINCT FROM initial_value
            """,
            Integer.class,
            draftId);
    assertThat(edited).isEqualTo(1);
  }

  private UUID readyCapture() {
    return insertCapture("N-001", UUID.randomUUID(), insertReadyAudio("N-001", UUID.randomUUID()));
  }

  private UUID insertReadyAudio(String staffId, UUID clientUploadId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO audio_asset
            (id, owner_staff_id, client_upload_id, object_key, mime_type,
             size_bytes, duration_ms, checksum, status)
        VALUES (?, ?, ?, ?, 'audio/mp4', 1024, 1000,
                '47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=', 'READY')
        """,
        id,
        staffId,
        clientUploadId,
        "recordings/" + id + ".m4a");
    return id;
  }

  private UUID insertCapture(String staffId, UUID clientCaptureId, UUID audioAssetId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO capture
            (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at)
        VALUES (?, ?, ?, ?, 'ROUNDING', now())
        """,
        id,
        staffId,
        clientCaptureId,
        audioAssetId);
    return id;
  }

  private UUID insertUtterance(
      UUID captureId, int sequence, long startMs, long endMs, double confidence) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO utterance
            (id, capture_id, sequence, speaker_label, speaker, text,
             start_ms, end_ms, confidence)
        VALUES (?, ?, ?, 'SPEAKER_1', 'PATIENT', '무릎이 아파요.', ?, ?, ?)
        """,
        id,
        captureId,
        sequence,
        startMs,
        endMs,
        confidence);
    return id;
  }

  private UUID insertMatchedDraft(UUID captureId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft
            (id, capture_id, status, emr_patient_id,
             patient_match_status, patient_match_method,
             initial_match_status, initial_match_method, initial_emr_patient_id)
        VALUES (?, ?, 'DRAFT', 'P-0001', 'MATCHED', 'TAG_PROXIMITY',
                'MATCHED', 'TAG_PROXIMITY', 'P-0001')
        """,
        id,
        captureId);
    return id;
  }

  private UUID insertReviewRequiredDraft(UUID captureId) {
    UUID id = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO draft (id, capture_id, status, patient_match_status, initial_match_status)
        VALUES (?, ?, 'DRAFT', 'REVIEW_REQUIRED', 'REVIEW_REQUIRED')
        """,
        id,
        captureId);
    return id;
  }

  private UUID insertDraftField(UUID draftId, String fieldKey, String value) {
    UUID id = UUID.randomUUID();
    // capture_id는 초안에서 그대로 가져온다
    jdbcTemplate.update(
        """
        INSERT INTO draft_field
            (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source)
        SELECT ?, id, capture_id, ?, ?, 'LLM', ?, 'LLM'
          FROM draft WHERE id = ?
        """,
        id,
        fieldKey,
        value,
        value,
        draftId);
    return id;
  }

  private void insertEvidence(
      UUID draftFieldId, UUID captureId, UUID utteranceId, long startMs, long endMs) {
    jdbcTemplate.update(
        """
        INSERT INTO draft_field_evidence
            (id, draft_field_id, capture_id, utterance_id, start_ms, end_ms)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID(),
        draftFieldId,
        captureId,
        utteranceId,
        startMs,
        endMs);
  }

  private DraftField savedField(UUID captureId) {
    Draft draft =
        draftRepository.saveAndFlush(
            Draft.matched(captureId, "P-0001", PatientMatchMethod.TAG_PROXIMITY, null));
    return draftFieldRepository.saveAndFlush(
        DraftField.valued(draft, "data", "통증 호소함", FieldSource.LLM));
  }

  private Utterance savedUtterance(UUID captureId, long startMs, long endMs) {
    return utteranceRepository.saveAndFlush(
        Utterance.transcribed(
            captureId, 1, "SPEAKER_1", Speaker.PATIENT, "무릎이 아파요.", startMs, endMs, 0.9));
  }
}
