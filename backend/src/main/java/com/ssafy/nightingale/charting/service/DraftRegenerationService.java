package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.ai.FdarExtractionException;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 간호사 작성은 독립적으로 진행한다. 환자가 바뀌면 이전 환자 기준 AI 응답은 버린다. */
@Service
@RequiredArgsConstructor
@Slf4j
public class DraftRegenerationService {
  private final DraftRepository drafts;
  private final DraftFieldRepository fields;
  private final CaptureRepository captures;
  private final DraftGenerationService generation;
  private final DraftRegenerationWriter writer;
  private final DraftReadyNotifier notifier;
  private final ChartingProperties properties;

  public void regenerate(UUID id) {
    var draft = drafts.findById(id).orElse(null);
    if (draft == null
        || !DraftRegenerationPolicy.due(
            draft,
            fields.findByDraftId(id),
            properties.draftGeneration().regeneration().maxAttempts(),
            Instant.now())) return;
    FdarExtractionResult extraction = FdarExtractionResult.empty();
    GenerationOutcome outcome;
    try {
      extraction = generation.extract(draft.getCaptureId(), draft.getEmrPatientId());
      outcome = GenerationOutcome.SUCCEEDED;
    } catch (FdarExtractionException e) {
      outcome = GenerationOutcome.valueOf(e.getFailure().name());
    } catch (RuntimeException e) {
      outcome = GenerationOutcome.UNEXPECTED_ERROR;
      log.warn(
          "Draft regeneration extraction failed draftId={} error={}", id, e.getClass().getName());
    }
    if (writer.apply(
        id,
        draft.getGenerationRevision(),
        draft.getGenerationAttempt(),
        outcome,
        extraction,
        Instant.now())) {
      // 실패 중단·상한 도달도 조회 상태를 갱신. 병동별 예외 격리는 notifier가 담당한다.
      var capture = captures.findById(draft.getCaptureId()).orElseThrow();
      notifier.draftSaved(
          capture,
          new PatientMatch(
              draft.getPatientMatchStatus(),
              draft.getEmrPatientId(),
              draft.getPatientMatchMethod(),
              draft.getPatientMatchReason()),
          id);
    }
  }
}
