package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.ai.FdarExtractionCommand;
import com.ssafy.nightingale.charting.ai.FdarExtractionException;
import com.ssafy.nightingale.charting.ai.FdarExtractionFailure;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.ai.FdarExtractionService;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/** #320 순서·분기. DB 저장 자체는 DraftGenerationIntegrationTest */
@ExtendWith(MockitoExtension.class)
class DraftGenerationServiceTest {

  private static final List<String> FDAR = List.of("focus", "data", "action", "response");

  @Mock private CaptureRepository captureRepository;
  @Mock private DraftRepository draftRepository;
  @Mock private PatientMatcher patientMatcher;
  @Mock private EmrPatientService emrPatientService;
  @Mock private FdarExtractionService extractionService;
  @Mock private DraftGenerationWriter writer;
  @Mock private DraftReadyNotifier readyNotifier;

  private DraftGenerationService service;
  private Capture capture;

  @BeforeEach
  void setUp() {
    service =
        new DraftGenerationService(
            captureRepository,
            draftRepository,
            patientMatcher,
            emrPatientService,
            extractionService,
            writer,
            new TemplateCatalog(),
            readyNotifier);
    capture =
        Capture.record(
            "N-001",
            UUID.randomUUID(),
            UUID.randomUUID(),
            TemplateType.ROUNDING,
            Instant.parse("2026-11-05T01:00:00Z"),
            null,
            "W-1");
    ReflectionTestUtils.setField(capture, "id", UUID.randomUUID());
  }

  @Test
  void existingDraftIsNotGeneratedAgain() {
    given(draftRepository.findByCaptureId(capture.getId()))
        .willReturn(Optional.of(Draft.reviewRequired(capture.getId(), "x")));

    assertThat(service.generate(capture.getId())).isEmpty();
    verify(patientMatcher, never()).match(any());
    verify(writer, never()).save(any(), any(), any(), anyList(), any(GenerationOutcome.class));
    verify(readyNotifier, never()).draftSaved(any(), any(), any());
  }

  @Test
  void reviewRequiredSkipsEmrAndModelAndSavesAnEmptyDraft() {
    readyCapture();
    PatientMatch match = PatientMatch.reviewRequired(PatientMatcher.REASON_NO_CANDIDATE);
    given(patientMatcher.match(capture)).willReturn(match);
    UUID draftId = UUID.randomUUID();
    given(
            writer.save(
                eq(capture.getId()),
                eq(match),
                argThat(r -> r.fields().isEmpty()),
                eq(FDAR),
                any(GenerationOutcome.class)))
        .willReturn(draftId);

    assertThat(service.generate(capture.getId())).contains(draftId);
    verify(emrPatientService, never()).find(any());
    verify(extractionService, never()).extract(any());
    // - 저장한 실행에서 알림 한 번
    verify(readyNotifier).draftSaved(capture, match, draftId);
  }

  @Test
  void matchedPatientNameIsUsedOnlyForTheExtractionCommand() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    givenWard();
    FdarExtractionResult extracted = FdarExtractionResult.empty();
    given(
            extractionService.extract(
                new FdarExtractionCommand(capture.getId(), "김영희", List.of("박순자"))))
        .willReturn(extracted);
    given(writer.save(capture.getId(), match, extracted, FDAR, GenerationOutcome.SUCCEEDED))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
  }

  @Test
  void emrOutageKeepsTheMatchAndSavesEmptyFieldsWithoutCallingTheModel() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    given(emrPatientService.find("P-001")).willThrow(new EmrUnavailableException());
    given(
            writer.save(
                eq(capture.getId()),
                eq(match),
                argThat(r -> r.fields().isEmpty()),
                eq(FDAR),
                any(GenerationOutcome.class)))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
    verify(extractionService, never()).extract(any());
  }

  @Test
  void modelFailureStillSavesTheMatchedDraft() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    givenWard();
    given(extractionService.extract(any()))
        .willThrow(new FdarExtractionException(FdarExtractionFailure.TIMEOUT));
    given(
            writer.save(
                eq(capture.getId()),
                eq(match),
                argThat(r -> r.fields().isEmpty()),
                eq(FDAR),
                any(GenerationOutcome.class)))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
  }

  @Test
  void wardPatientWithoutNameIsSkippedInsteadOfEmptyingTheDraft() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    EmrPatient matched = patient("P-001", "김영희");
    given(emrPatientService.find("P-001")).willReturn(Optional.of(matched));
    given(emrPatientService.listAdmitted("W-1"))
        .willReturn(List.of(matched, patient("P-002", null), patient("P-003", "박순자")));
    FdarExtractionResult extracted = FdarExtractionResult.empty();
    given(
            extractionService.extract(
                new FdarExtractionCommand(capture.getId(), "김영희", List.of("박순자"))))
        .willReturn(extracted);
    given(writer.save(capture.getId(), match, extracted, FDAR, GenerationOutcome.SUCCEEDED))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
    verify(extractionService).extract(any());
  }

  @Test
  void wardRosterOutageAlsoKeepsTheModelUncalled() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    given(emrPatientService.find("P-001")).willReturn(Optional.of(patient("P-001", "김영희")));
    given(emrPatientService.listAdmitted("W-1")).willThrow(new EmrUnavailableException());
    given(
            writer.save(
                eq(capture.getId()),
                eq(match),
                argThat(r -> r.fields().isEmpty()),
                eq(FDAR),
                any(GenerationOutcome.class)))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
    verify(extractionService, never()).extract(any());
  }

  @Test
  void unexpectedExtractionErrorStillSavesTheMatchedDraft() {
    readyCapture();
    PatientMatch match = PatientMatch.matched("P-001", PatientMatcher.REASON_MATCHED);
    given(patientMatcher.match(capture)).willReturn(match);
    givenWard();
    given(extractionService.extract(any())).willThrow(new IllegalStateException("boom"));
    given(
            writer.save(
                eq(capture.getId()),
                eq(match),
                argThat(r -> r.fields().isEmpty()),
                eq(FDAR),
                any(GenerationOutcome.class)))
        .willReturn(UUID.randomUUID());

    assertThat(service.generate(capture.getId())).isPresent();
  }

  @Test
  void losingTheUniqueRaceReturnsEmptyAfterRereadingOutsideTheTransaction() {
    given(draftRepository.findByCaptureId(capture.getId()))
        .willReturn(Optional.empty())
        .willReturn(Optional.of(Draft.reviewRequired(capture.getId(), "x")));
    given(captureRepository.findById(capture.getId())).willReturn(Optional.of(capture));
    given(patientMatcher.match(capture))
        .willReturn(PatientMatch.reviewRequired(PatientMatcher.REASON_NO_CANDIDATE));
    given(writer.save(any(), any(), any(), anyList(), any(GenerationOutcome.class)))
        .willThrow(new DataIntegrityViolationException("uk_draft_capture"));

    assertThat(service.generate(capture.getId())).isEmpty();
    // - 경쟁에서 진 실행은 알림 없음(이긴 실행이 보냄)
    verify(readyNotifier, never()).draftSaved(any(), any(), any());
  }

  @Test
  void saveFailureSendsNoNotification() {
    readyCapture();
    given(patientMatcher.match(capture))
        .willReturn(PatientMatch.reviewRequired(PatientMatcher.REASON_NO_CANDIDATE));
    // - 필드·근거 저장이나 커밋 실패(유일 제약 경쟁이 아닌 예외)
    given(writer.save(any(), any(), any(), anyList(), any(GenerationOutcome.class)))
        .willThrow(new IllegalStateException("commit failed"));

    assertThatThrownBy(() -> service.generate(capture.getId()))
        .isInstanceOf(IllegalStateException.class);
    verify(readyNotifier, never()).draftSaved(any(), any(), any());
  }

  @Test
  void integrityFailureWithoutAnExistingDraftSendsNoNotification() {
    given(draftRepository.findByCaptureId(capture.getId())).willReturn(Optional.empty());
    given(captureRepository.findById(capture.getId())).willReturn(Optional.of(capture));
    given(patientMatcher.match(capture))
        .willReturn(PatientMatch.reviewRequired(PatientMatcher.REASON_NO_CANDIDATE));
    // - 경쟁이 아닌 제약 위반(근거·필드 제약 등): 다시 읽어도 초안 없음 → 예외 그대로
    given(writer.save(any(), any(), any(), anyList(), any(GenerationOutcome.class)))
        .willThrow(new DataIntegrityViolationException("fk_draft_field_evidence"));

    assertThatThrownBy(() -> service.generate(capture.getId()))
        .isInstanceOf(DataIntegrityViolationException.class);
    verify(readyNotifier, never()).draftSaved(any(), any(), any());
  }

  /** 매칭 환자 P-001(김영희)과 같은 병동 W-1 의 다른 환자 박순자 */
  private void givenWard() {
    EmrPatient matched = patient("P-001", "김영희");
    given(emrPatientService.find("P-001")).willReturn(Optional.of(matched));
    given(emrPatientService.listAdmitted("W-1"))
        .willReturn(List.of(matched, patient("P-002", "박순자")));
  }

  private void readyCapture() {
    given(draftRepository.findByCaptureId(capture.getId())).willReturn(Optional.empty());
    given(captureRepository.findById(capture.getId())).willReturn(Optional.of(capture));
  }

  private static EmrPatient patient(String id, String name) {
    return new EmrPatient(
        id,
        "W-1",
        name,
        LocalDate.of(1940, 1, 1),
        "F",
        "301",
        1,
        false,
        null,
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.parse("2026-11-01T00:00:00Z"));
  }
}
