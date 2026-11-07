package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** AI revision·시도 횟수로 결과를 검증한다. 간호사 필드·편집 version은 변경하지 않는다. */
@Component
@RequiredArgsConstructor
public class DraftRegenerationWriter {
  private final DraftRepository drafts;
  private final DraftFieldRepository fields;
  private final CaptureRepository captures;
  private final DraftGenerationWriter fieldWriter;
  private final TemplateCatalog templates;
  private final ChartingProperties properties;

  @Transactional
  public boolean apply(
      UUID id,
      int expectedRevision,
      int expectedAttempt,
      GenerationOutcome outcome,
      FdarExtractionResult extraction,
      Instant now) {
    Draft draft = drafts.lockById(id).orElse(null);
    var settings = properties.draftGeneration().regeneration();
    if (draft == null
        || draft.getGenerationRevision() != expectedRevision
        || draft.getGenerationAttempt() != expectedAttempt
        || !DraftRegenerationPolicy.due(
            draft, fields.findByDraftId(id), settings.maxAttempts(), now)) return false;
    int attempt = expectedAttempt + 1;
    Instant next =
        outcome.retryable() && attempt < settings.maxAttempts()
            ? now.plus(settings.retryDelay().multipliedBy(attempt))
            : null;
    if (outcome == GenerationOutcome.SUCCEEDED) {
      var capture = captures.findById(draft.getCaptureId()).orElseThrow();
      var keys =
          templates.get(capture.getTemplateType()).fields().stream()
              .map(TemplateCatalog.FieldDefinition::key)
              .toList();
      fieldWriter.writeFields(draft, extraction, keys, true);
    }
    // JPA @Version이 붙은 Draft를 dirty로 만들지 않고 AI 컬럼만 변경한다.
    return drafts.recordGeneration(id, expectedRevision, outcome, attempt, next) == 1;
  }
}
