package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.ai.FdarExtractionException;
import com.ssafy.nightingale.charting.ai.FdarExtractionFailure;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.EvidenceRef;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.ExtractedField;
import com.ssafy.nightingale.charting.ai.FdarModelOutput;
import com.ssafy.nightingale.charting.dto.DraftFieldsUpdateRequest;
import com.ssafy.nightingale.charting.dto.DraftFieldsUpdateRequest.FieldValue;
import com.ssafy.nightingale.charting.service.DraftConfirmService;
import com.ssafy.nightingale.charting.service.DraftGenerationQueue;
import com.ssafy.nightingale.charting.service.DraftGenerationRecovery;
import com.ssafy.nightingale.charting.service.DraftGenerationRecoveryStore;
import com.ssafy.nightingale.charting.service.DraftGenerationService;
import com.ssafy.nightingale.charting.service.DraftGenerationWriter;
import com.ssafy.nightingale.charting.service.DraftPatientWriter;
import com.ssafy.nightingale.charting.service.DraftQueryService;
import com.ssafy.nightingale.charting.service.DraftRegenerationService;
import com.ssafy.nightingale.charting.service.DraftRegenerationWriter;
import com.ssafy.nightingale.charting.service.DraftService;
import com.ssafy.nightingale.charting.service.PatientMatch;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** #594: 실제 PostgreSQL의 예약·잠금·편집 경합과 롤백. GMS·EMR만 가짜로 둔다. */
class DraftRegenerationIntegrationTest extends AbstractIntegrationTest {
  private static final String STAFF = "T594-nurse";
  @Autowired JdbcTemplate jdbc;
  @Autowired DraftGenerationService generation;
  @Autowired DraftGenerationWriter initialWriter;
  @Autowired DraftConfirmService confirmService;
  @Autowired DraftRegenerationService regeneration;
  @Autowired DraftRegenerationWriter writer;
  @Autowired DraftPatientWriter patientWriter;
  @Autowired DraftService draftService;
  @Autowired DraftQueryService queryService;
  @Autowired DraftGenerationRecoveryStore recoveryStore;
  @Autowired ChartingProperties properties;
  @Autowired PlatformTransactionManager transactionManager;

  @AfterEach
  void clean() {
    jdbc.update(
        "DELETE FROM draft_field_evidence WHERE capture_id IN (SELECT id FROM capture WHERE staff_id=?)",
        STAFF);
    jdbc.update(
        "DELETE FROM draft_field WHERE capture_id IN (SELECT id FROM capture WHERE staff_id=?)",
        STAFF);
    jdbc.update(
        "DELETE FROM draft WHERE capture_id IN (SELECT id FROM capture WHERE staff_id=?)", STAFF);
    jdbc.update(
        "DELETE FROM utterance WHERE capture_id IN (SELECT id FROM capture WHERE staff_id=?)",
        STAFF);
    jdbc.update("DELETE FROM capture WHERE staff_id=?", STAFF);
    jdbc.update("DELETE FROM audio_asset WHERE owner_staff_id=?", STAFF);
  }

  @Test
  void skippedDraftStartsAtZeroAndPatientAssignmentAtomicallyReservesGeneration() {
    UUID capture = capture(Instant.now());
    UUID id = generation.generate(capture).orElseThrow();
    assertThat(row(id))
        .containsEntry("generation_outcome", "SKIPPED_NO_MATCH")
        .containsEntry("generation_attempt", 0);
    assertThat(draftService.review(id).generationState())
        .isEqualTo(GenerationState.WAITING_PATIENT);
    // 큐가 꺼져 있어도 예약은 커밋되어 회수 후보로 남는다.
    assertThat(patientWriter.assign(id, 0, "P594", Instant.now())).isTrue();
    assertThat(row(id).get("next_generation_at")).isNotNull();
    assertThat(recoveryStore.candidates(Instant.now(), 100)).anyMatch(c -> c.id().equals(id));
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.GENERATING);
  }

  @Test
  void successReplacesAiValuesAndEvidenceAndRaisesOnlyGenerationRevision() {
    UUID id = failedDraft("TIMEOUT", 1);
    var output = result(id, "두통");
    assertThat(writer.apply(id, 0, 1, GenerationOutcome.SUCCEEDED, output, Instant.now())).isTrue();
    assertThat(row(id))
        .containsEntry("generation_outcome", "SUCCEEDED")
        .containsEntry("generation_attempt", 2)
        .containsEntry("version", 0)
        .containsEntry("generation_revision", 1);
    assertThat(
            jdbc.queryForMap(
                "SELECT value, initial_value, initial_source FROM draft_field WHERE draft_id=? AND field_key='focus'",
                id))
        .containsEntry("value", null)
        .containsEntry("initial_value", "두통")
        .containsEntry("initial_source", "LLM");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM draft_field_evidence WHERE capture_id=(SELECT capture_id FROM draft WHERE id=?)",
                Integer.class,
                id))
        .isEqualTo(1);
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.READY);
    assertThat(
            queryService
                .findByPatient("P594", LocalDate.now(DraftQueryService.HOSPITAL_ZONE))
                .getFirst()
                .generationState())
        .isEqualTo(GenerationState.READY);
    assertThat(row(id).get("next_generation_at")).isNull();
  }

  @Test
  void failuresAreFencedByGenerationRevisionAndAttemptAndStopAtTheLimit() {
    UUID id = failedDraft("TIMEOUT", 1);
    Instant now = Instant.now();
    assertThat(writer.apply(id, 0, 1, GenerationOutcome.TIMEOUT, FdarExtractionResult.empty(), now))
        .isTrue();
    assertThat(writer.apply(id, 0, 1, GenerationOutcome.TIMEOUT, FdarExtractionResult.empty(), now))
        .isFalse();
    assertThat(row(id))
        .containsEntry("generation_attempt", 2)
        .containsEntry("version", 0)
        .containsEntry("generation_revision", 1);
    assertThat(((Timestamp) row(id).get("next_generation_at")).toInstant())
        .isAfter(now.plusSeconds(119));
    jdbc.update("UPDATE draft SET next_generation_at=now()-interval '1 second' WHERE id=?", id);
    assertThat(
            writer.apply(
                id, 1, 2, GenerationOutcome.TIMEOUT, FdarExtractionResult.empty(), Instant.now()))
        .isTrue();
    assertThat(row(id))
        .containsEntry("generation_attempt", 3)
        .containsEntry("next_generation_at", null);
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.FAILED);
    assertThat(recoveryStore.candidates(Instant.now(), 100)).noneMatch(c -> c.id().equals(id));
  }

  @Test
  void enteringThenDeletingNurseFieldsDoesNotAffectAiRegeneration() {
    UUID id = failedDraft("TIMEOUT", 1);
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(0, List.of(new FieldValue("focus", "직접 작성"))));
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(1, List.of(new FieldValue("focus", null))));
    assertThat(row(id).get("next_generation_at")).isNotNull();
    assertThat(
            writer.apply(id, 0, 1, GenerationOutcome.SUCCEEDED, result(id, "AI 두통"), Instant.now()))
        .isTrue();
    assertThat(row(id)).containsEntry("version", 2).containsEntry("generation_revision", 1);
    assertThat(draftService.review(id).fields().getFirst().value()).isNull();
    assertThat(draftService.review(id).aiFields().getFirst().value()).isEqualTo("AI 두통");
  }

  @Test
  void savingAnUnchangedEmptyFieldDoesNotCancelTheReservation() {
    UUID id = failedDraft("TIMEOUT", 1);
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(0, List.of(new FieldValue("focus", null))));
    assertThat(row(id).get("next_generation_at")).isNotNull();
    assertThat(
            writer.apply(
                id, 0, 1, GenerationOutcome.SUCCEEDED, FdarExtractionResult.empty(), Instant.now()))
        .isTrue();
  }

  @Test
  void aiCompletionDoesNotOverwriteNurseTextOrInvalidateHerEditingVersion() {
    UUID id = failedDraft("TIMEOUT", 1);
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(0, List.of(new FieldValue("focus", "간호사 판단"))));
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.GENERATING);
    assertThat(
            writer.apply(id, 0, 1, GenerationOutcome.SUCCEEDED, result(id, "AI 제안"), Instant.now()))
        .isTrue();
    var review = draftService.review(id);
    assertThat(review.version()).isEqualTo(1);
    assertThat(review.generationRevision()).isEqualTo(1);
    assertThat(review.fields().getFirst().value()).isEqualTo("간호사 판단");
    assertThat(review.fields().getFirst().evidence()).isEmpty();
    assertThat(review.aiFields().getFirst().value()).isEqualTo("AI 제안");
    assertThat(review.aiFields().getFirst().evidence()).hasSize(1);
    // 재생성 전 알고 있던 간호사 version으로 그대로 저장할 수 있다.
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(1, List.of(new FieldValue("data", "새로 작성한 관찰"))));
    assertThat(draftService.review(id).version()).isEqualTo(2);
  }

  @Test
  void onlyTheNurseWrittenBodyCanBeConfirmedAndSentToTheEmr() throws Exception {
    UUID id = failedDraft("TIMEOUT", 1);
    givenPatient("P594");
    assertThat(
            writer.apply(
                id, 0, 1, GenerationOutcome.SUCCEEDED, result(id, "AI 두통 제안"), Instant.now()))
        .isTrue();
    assertThat(draftService.review(id).fields()).allMatch(f -> f.value() == null);
    assertThatThrownBy(() -> confirmService.confirm(id, 0, STAFF))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CHARTING_FOCUS_REQUIRED));
    draftService.updateFields(
        id,
        new DraftFieldsUpdateRequest(
            0,
            List.of(
                new FieldValue("focus", "간호사가 확정한 Focus"), new FieldValue("data", "간호사가 작성한 관찰"))));
    given(emrNursingRecordClient.send(any()))
        .willReturn(new NursingRecordSendResult.Saved("EMR594"));
    confirmService.confirm(id, 1, STAFF);
    awaitEmrSendIdle();
    var sent = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient).send(sent.capture());
    assertThat(sent.getValue().fields())
        .contains(
            new EmrNursingRecord.Field("focus", "간호사가 확정한 Focus"),
            new EmrNursingRecord.Field("data", "간호사가 작성한 관찰"));
    assertThat(sent.getValue().fields()).noneMatch(f -> f.value().contains("AI 두통"));
    assertThat(row(id)).containsEntry("status", "SENT");
  }

  @Test
  void changingPatientInvalidatesOnlyTheAiReferenceAndPreservesNurseWriting() {
    UUID id = failedDraft("TIMEOUT", 1);
    writer.apply(id, 0, 1, GenerationOutcome.SUCCEEDED, result(id, "이전 환자 AI"), Instant.now());
    draftService.updateFields(
        id, new DraftFieldsUpdateRequest(0, List.of(new FieldValue("focus", "간호사 작성 중"))));
    assertThat(patientWriter.assign(id, 1, "P594-other", Instant.now())).isTrue();
    var review = draftService.review(id);
    assertThat(review.fields().getFirst().value()).isEqualTo("간호사 작성 중");
    assertThat(review.aiFields()).allMatch(f -> f.value() == null && f.evidence().isEmpty());
    assertThat(review.generationRevision()).isEqualTo(2);
    assertThat(review.generationState()).isEqualTo(GenerationState.GENERATING);
  }

  @Test
  void patientChangeDiscardsTheOldResponseButKeepsTheNewReservation() {
    UUID id = failedDraft("TIMEOUT", 1);
    assertThat(patientWriter.assign(id, 0, "P594-other", Instant.now())).isTrue();
    assertThat(
            writer.apply(
                id, 0, 1, GenerationOutcome.SUCCEEDED, FdarExtractionResult.empty(), Instant.now()))
        .isFalse();
    assertThat(row(id))
        .containsEntry("emr_patient_id", "P594-other")
        .containsEntry("generation_attempt", 0);
    assertThat(row(id).get("next_generation_at")).isNotNull();
  }

  @Test
  void changingPatientStartsAiGenerationForLegacyNullOutcome() {
    UUID id = failedDraft(null, 0);
    jdbc.update("UPDATE draft SET next_generation_at=NULL WHERE id=?", id);
    assertThat(patientWriter.assign(id, 0, "P594-new", Instant.now())).isTrue();
    assertThat(row(id))
        .containsEntry("generation_outcome", "SKIPPED_NO_MATCH")
        .containsEntry("generation_attempt", 0)
        .containsEntry("generation_revision", 1);
    assertThat(row(id).get("next_generation_at")).isNotNull();
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.GENERATING);
    givenPatient("P594-new");
    given(fdarModelClient.generate(any()))
        .willReturn(
            new FdarModelOutput(Map.of("focus", new FdarModelOutput.Field("두통", List.of("u1")))));
    regeneration.regenerate(id);
    assertThat(draftService.review(id).aiFields().getFirst().value()).isEqualTo("두통");
    assertThat(draftService.review(id).fields()).allMatch(f -> f.value() == null);
  }

  @Test
  void newPatientGetsASeparateAttemptBudgetAndOldRevisionCannotApply() {
    UUID id = failedDraft("TIMEOUT", 3);
    jdbc.update("UPDATE draft SET next_generation_at=NULL WHERE id=?", id);
    assertThat(patientWriter.assign(id, 0, "P594-new", Instant.now())).isTrue();
    assertThat(row(id))
        .containsEntry("generation_attempt", 0)
        .containsEntry("generation_revision", 1);
    assertThat(
            writer.apply(id, 0, 3, GenerationOutcome.SUCCEEDED, result(id, "이전 환자"), Instant.now()))
        .isFalse();
    assertThat(
            writer.apply(id, 1, 0, GenerationOutcome.SUCCEEDED, result(id, "새 환자"), Instant.now()))
        .isTrue();
    assertThat(row(id)).containsEntry("generation_attempt", 1);
    assertThat(draftService.review(id).aiFields().getFirst().value()).isEqualTo("새 환자");
  }

  @Test
  void selectingTheSamePatientPreservesBackoffAndAttemptBudget() {
    UUID id = failedDraft("TIMEOUT", 1);
    jdbc.update("UPDATE draft SET next_generation_at=now()+interval '10 minutes' WHERE id=?", id);
    Object next = row(id).get("next_generation_at");
    assertThat(patientWriter.assign(id, 0, "P594", Instant.now())).isFalse();
    assertThat(row(id))
        .containsEntry("next_generation_at", next)
        .containsEntry("generation_attempt", 1)
        .containsEntry("generation_revision", 0);
    assertThat(recoveryStore.regenerationDue(id, Instant.now())).isFalse();
    UUID exhausted = failedDraft("TIMEOUT", 3);
    jdbc.update("UPDATE draft SET next_generation_at=NULL WHERE id=?", exhausted);
    assertThat(patientWriter.assign(exhausted, 0, "P594", Instant.now())).isFalse();
    assertThat(row(exhausted))
        .containsEntry("generation_attempt", 3)
        .containsEntry("next_generation_at", null);
  }

  @Test
  void patientAndReservationRollbackTogether() {
    UUID id = generation.generate(capture(Instant.now())).orElseThrow();
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            tx -> {
              patientWriter.assign(id, 0, "P594", Instant.now());
              tx.setRollbackOnly();
            });
    assertThat(row(id))
        .containsEntry("patient_match_status", "REVIEW_REQUIRED")
        .containsEntry("next_generation_at", null)
        .containsEntry("version", 0);
  }

  @Test
  void failedEvidenceSaveRollsBackFieldsOutcomeAttemptAndVersion() {
    UUID id = failedDraft("TIMEOUT", 1);
    var invalid =
        new FdarExtractionResult(
            Map.of(
                "focus",
                new ExtractedField("두통", List.of(new EvidenceRef(UUID.randomUUID(), 0, 1)))),
            Map.of());
    assertThatThrownBy(
            () -> writer.apply(id, 0, 1, GenerationOutcome.SUCCEEDED, invalid, Instant.now()))
        .isInstanceOf(RuntimeException.class);
    assertThat(row(id))
        .containsEntry("generation_outcome", "TIMEOUT")
        .containsEntry("generation_attempt", 1)
        .containsEntry("version", 0);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM draft_field WHERE draft_id=? AND value IS NOT NULL",
                Integer.class,
                id))
        .isZero();
  }

  @Test
  void exhaustionIsExcludedBeforeTheBatchLimitAndCaptureLeaseSurvivesRestart() {
    Instant now = Instant.now();
    for (int i = 0; i < 20; i++) {
      UUID exhausted = capture(now.minusSeconds(600));
      jdbc.update("UPDATE capture SET generation_attempt=5 WHERE id=?", exhausted);
    }
    UUID eligible = capture(now.minusSeconds(300));
    UUID young = capture(now);
    UUID old = capture(now.minus(Duration.ofHours(25)));
    assertThat(recoveryStore.candidates(now, 1))
        .extracting(DraftGenerationRecoveryStore.Candidate::id)
        .containsExactly(eligible);
    assertThat(recoveryStore.claimCapture(eligible, now)).contains(1);
    assertThat(recoveryStore.claimCapture(eligible, now)).isEmpty();
    assertThat(recoveryStore.candidates(now, 100))
        .noneMatch(c -> c.id().equals(eligible) || c.id().equals(young) || c.id().equals(old));
    assertThat(recoveryStore.candidates(now.plusSeconds(121), 100))
        .anyMatch(c -> c.id().equals(eligible));
  }

  @Test
  void settingsAndValidationFailuresNeverBecomeCandidates() {
    for (String outcome : List.of("CONFIG_ERROR", "INVALID_RESPONSE", "UNEXPECTED_ERROR")) {
      UUID id = failedDraft(outcome, 1);
      assertThat(recoveryStore.candidates(Instant.now(), 100)).noneMatch(c -> c.id().equals(id));
      assertThat(
              writer.apply(
                  id,
                  0,
                  1,
                  GenerationOutcome.SUCCEEDED,
                  FdarExtractionResult.empty(),
                  Instant.now()))
          .isFalse();
    }
  }

  @Test
  void regeneratedOutputIsReadFromTheCurrentPatientAndNotifiesOnce() {
    UUID id = failedDraft("TIMEOUT", 1);
    givenPatient("P594");
    given(fdarModelClient.generate(any()))
        .willReturn(
            new FdarModelOutput(Map.of("focus", new FdarModelOutput.Field("두통", List.of("u1")))));
    clearInvocations(realtimePublisher);
    regeneration.regenerate(id);
    assertThat(row(id)).containsEntry("generation_outcome", "SUCCEEDED");
    verify(realtimePublisher).broadcast(eq("ward-3"), eq(ChartingMessageTypes.DRAFT_READY), any());
  }

  @Test
  void bothConcurrentResultsCannotBeApplied() throws Exception {
    UUID id = failedDraft("TIMEOUT", 1);
    var pool = Executors.newFixedThreadPool(2);
    var start = new CountDownLatch(1);
    try {
      var a =
          pool.submit(
              () -> {
                start.await();
                return writer.apply(
                    id,
                    0,
                    1,
                    GenerationOutcome.TIMEOUT,
                    FdarExtractionResult.empty(),
                    Instant.now());
              });
      var b =
          pool.submit(
              () -> {
                start.await();
                return writer.apply(
                    id,
                    0,
                    1,
                    GenerationOutcome.TIMEOUT,
                    FdarExtractionResult.empty(),
                    Instant.now());
              });
      start.countDown();
      assertThat(List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
      assertThat(row(id))
          .containsEntry("generation_attempt", 2)
          .containsEntry("version", 0)
          .containsEntry("generation_revision", 1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void recoveryActuallyCreatesMissingDraftsAndUsesTheSameNotificationPath() throws Exception {
    UUID id = capture(Instant.now().minusSeconds(300));
    var defaults = properties.draftGeneration();
    var enabled =
        new ChartingProperties(
            new ChartingProperties.DraftGeneration(
                true, 1, 5, defaults.recovery(), defaults.regeneration()));
    var queue = new DraftGenerationQueue(generation, regeneration, recoveryStore, enabled);
    try {
      var recovery = new DraftGenerationRecovery(recoveryStore, queue, enabled);
      assertThat(recovery.recover()).isPositive();
      assertThat(queue.awaitIdle(Duration.ofSeconds(5))).isTrue();
      UUID draft = jdbc.queryForObject("SELECT id FROM draft WHERE capture_id=?", UUID.class, id);
      assertThat(row(draft)).containsEntry("generation_outcome", "SKIPPED_NO_MATCH");
      verify(realtimePublisher)
          .broadcast(
              eq("ward-3"),
              eq(ChartingMessageTypes.BINDING_NEEDED),
              eq(new com.ssafy.nightingale.charting.dto.BindingNeededMessage(id, draft)));
    } finally {
      queue.shutdown();
    }
  }

  @Test
  void initialOutcomesPersistAttemptAndOnlyTransientFailuresAreScheduled() {
    for (GenerationOutcome outcome : GenerationOutcome.values()) {
      UUID capture = capture(Instant.now());
      PatientMatch match =
          outcome == GenerationOutcome.SKIPPED_NO_MATCH
              ? new PatientMatch(PatientMatchStatus.REVIEW_REQUIRED, null, null, "후보 없음")
              : new PatientMatch(
                  PatientMatchStatus.MATCHED, "P594", PatientMatchMethod.TAG_PROXIMITY, "자동 매칭");
      UUID id =
          initialWriter.save(
              capture,
              match,
              FdarExtractionResult.empty(),
              List.of("focus", "data", "action", "response"),
              outcome);
      assertThat(row(id))
          .containsEntry("generation_outcome", outcome.name())
          .containsEntry(
              "generation_attempt", outcome == GenerationOutcome.SKIPPED_NO_MATCH ? 0 : 1);
      assertThat(row(id).get("next_generation_at") != null)
          .isEqualTo(outcome.retryable() && outcome != GenerationOutcome.SKIPPED_NO_MATCH);
    }
  }

  @Test
  void terminalFailurePublishesStateAndCannotRetry() {
    UUID id = failedDraft("TIMEOUT", 2);
    givenPatient("P594");
    given(fdarModelClient.generate(any()))
        .willThrow(new FdarExtractionException(FdarExtractionFailure.TIMEOUT));
    regeneration.regenerate(id);
    assertThat(row(id))
        .containsEntry("generation_attempt", 3)
        .containsEntry("next_generation_at", null);
    verify(realtimePublisher).broadcast(eq("ward-3"), eq(ChartingMessageTypes.DRAFT_READY), any());
    assertThat(draftService.review(id).generationState()).isEqualTo(GenerationState.FAILED);
  }

  @Test
  void repeatedCaptureStorageFailuresStopAfterFiveExecutions() {
    Instant now = Instant.now();
    UUID id = capture(now.minusSeconds(300));
    for (int i = 1; i <= 5; i++) {
      assertThat(recoveryStore.claimCapture(id, now)).contains(i);
      recoveryStore.failedCapture(id, i, now);
      now = now.plusSeconds(61);
    }
    assertThat(recoveryStore.claimCapture(id, now)).isEmpty();
    assertThat(recoveryStore.candidates(now, 100)).noneMatch(c -> c.id().equals(id));
  }

  @Test
  void resolvingPatientSchedulesAndFillsTheSameDraftOnTheFirstActualAttempt() {
    UUID capture = capture(Instant.now());
    jdbc.update(
        "INSERT INTO utterance(capture_id,sequence,speaker_label,speaker,text,start_ms,end_ms) VALUES(?,1,'S1','PATIENT','머리가 아파요',0,1000)",
        capture);
    UUID id = generation.generate(capture).orElseThrow();
    givenPatient("P594");
    given(fdarModelClient.generate(any()))
        .willReturn(
            new FdarModelOutput(Map.of("focus", new FdarModelOutput.Field("두통", List.of("u1")))));
    draftService.resolveDictation(capture, "P594");
    assertThat(row(id)).containsEntry("generation_attempt", 0).containsEntry("version", 1);
    assertThat(row(id).get("next_generation_at")).isNotNull();
    regeneration.regenerate(id);
    assertThat(row(id))
        .containsEntry("generation_outcome", "SUCCEEDED")
        .containsEntry("generation_attempt", 1)
        .containsEntry("version", 1)
        .containsEntry("generation_revision", 2);
    assertThat(draftService.review(id).aiFields().getFirst().value()).isEqualTo("두통");
  }

  @Test
  void queueOverflowLeavesAnUnclaimedCaptureThatRecoveryCanGenerate() throws Exception {
    UUID first = capture(Instant.now().minusSeconds(300));
    UUID second = capture(Instant.now().minusSeconds(300));
    UUID rejected = capture(Instant.now().minusSeconds(300));
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var delegate = org.mockito.Mockito.mock(DraftGenerationService.class);
    willAnswer(
            call -> {
              UUID id = call.getArgument(0);
              if (id.equals(first)) {
                started.countDown();
                release.await(5, TimeUnit.SECONDS);
              }
              return generation.generate(id);
            })
        .given(delegate)
        .generate(any());
    var defaults = properties.draftGeneration();
    var enabled =
        new ChartingProperties(
            new ChartingProperties.DraftGeneration(
                true, 1, 1, defaults.recovery(), defaults.regeneration()));
    var queue = new DraftGenerationQueue(delegate, regeneration, recoveryStore, enabled);
    try {
      assertThat(queue.submitGenerate(first)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
      assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(queue.submitGenerate(second)).isEqualTo(DraftGenerationQueue.Submission.QUEUED);
      assertThat(queue.submitGenerate(rejected))
          .isEqualTo(DraftGenerationQueue.Submission.REJECTED);
      assertThat(
              jdbc.queryForObject(
                  "SELECT generation_attempt FROM capture WHERE id=?", Integer.class, rejected))
          .isZero();
      release.countDown();
      assertThat(queue.awaitIdle(Duration.ofSeconds(5))).isTrue();
      new DraftGenerationRecovery(recoveryStore, queue, enabled).recover();
      assertThat(queue.awaitIdle(Duration.ofSeconds(5))).isTrue();
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM draft WHERE capture_id=?", Integer.class, rejected))
          .isEqualTo(1);
    } finally {
      release.countDown();
      queue.shutdown();
    }
  }

  private UUID failedDraft(String outcome, int attempt) {
    UUID capture = capture(Instant.now());
    UUID id =
        jdbc.queryForObject(
            """
        INSERT INTO draft (capture_id,status,emr_patient_id,patient_match_status,patient_match_method,
          initial_match_status,initial_match_method,initial_emr_patient_id,generation_outcome,generation_attempt,next_generation_at)
        VALUES (?,'DRAFT','P594','MATCHED','TAG_PROXIMITY','MATCHED','TAG_PROXIMITY','P594',?,?,now()-interval '1 second') RETURNING id
        """,
            UUID.class,
            capture,
            outcome,
            attempt);
    for (String key : List.of("focus", "data", "action", "response"))
      jdbc.update(
          "INSERT INTO draft_field(draft_id,capture_id,field_key) VALUES(?,?,?)", id, capture, key);
    jdbc.update(
        "INSERT INTO utterance(capture_id,sequence,speaker_label,speaker,text,start_ms,end_ms) VALUES(?,1,'S1','PATIENT','머리가 아파요',0,1000)",
        capture);
    return id;
  }

  private UUID capture(Instant created) {
    UUID audio = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO audio_asset(id,owner_staff_id,client_upload_id,object_key,mime_type,size_bytes,duration_ms,checksum,status)
        VALUES(?,?,?,?,'audio/mp4',1,15000,'47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=','READY')
        """,
        audio,
        STAFF,
        UUID.randomUUID(),
        "recordings/" + audio);
    return jdbc.queryForObject(
        """
        INSERT INTO capture(staff_id,client_capture_id,audio_asset_id,template_type,captured_at,created_at,ward_id)
        VALUES(?,?,?,'ROUNDING',now(),?,'ward-3') RETURNING id
        """,
        UUID.class,
        STAFF,
        UUID.randomUUID(),
        audio,
        Timestamp.from(created));
  }

  private Map<String, Object> row(UUID id) {
    return jdbc.queryForMap("SELECT * FROM draft WHERE id=?", id);
  }

  private FdarExtractionResult result(UUID id, String text) {
    UUID utterance =
        jdbc.queryForObject(
            "SELECT id FROM utterance WHERE capture_id=(SELECT capture_id FROM draft WHERE id=?)",
            UUID.class,
            id);
    return new FdarExtractionResult(
        Map.of("focus", new ExtractedField(text, List.of(new EvidenceRef(utterance, 0, 1000)))),
        Map.of());
  }

  private void givenPatient(String id) {
    var patient =
        new EmrPatient(
            id,
            "ward-3",
            "김영희",
            LocalDate.of(1940, 1, 1),
            "F",
            "301",
            1,
            false,
            null,
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            Instant.now());
    given(emrPatientClient.find(id)).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted("ward-3")).willReturn(List.of(patient));
  }
}
