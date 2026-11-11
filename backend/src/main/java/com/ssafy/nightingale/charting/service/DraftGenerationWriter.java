package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.EvidenceRef;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.ExtractedField;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 생성된 초안 저장(#320). {@link DraftGenerationService} 만 부름
 *
 * <ul>
 *   <li>Draft·필드·근거를 한 트랜잭션으로 저장
 *   <li>Draft 를 먼저 flush: Capture 당 Draft 유일 제약(uk_draft_capture) 충돌을 필드 저장 전에 드러냄
 *   <li>템플릿 필드는 값이 없어도 빈 행으로 남김: 생성 시점의 null 도 initial 값으로 기록
 *   <li>근거 구간은 원본 발화 전체 구간. 같은 접수 소속은 {@link DraftFieldEvidence#link} 와 DB 복합 FK 로 재확인
 *   <li>낙상 후속 접수는 경보 행을 잠근 뒤 저장한다. AI 생성 중 경보가 낙상 아님으로 닫혔으면 초안을 만들지 않고 접수를 지운다(오경보 정리와 같은 잠금 순서: 경보
 *       → 초안)
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class DraftGenerationWriter {

  private final DraftRepository draftRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final DraftFieldEvidenceRepository evidenceRepository;
  private final UtteranceRepository utteranceRepository;
  private final ChartingProperties properties;
  private final CaptureRepository captureRepository;
  private final AlertService alertService;
  private final DraftDiscardService discardService;

  /** 오경보 정리로 지운 접수 음성의 삭제자 표시 */
  static final String DISMISSED_BY = "system:not-fall";

  /**
   * @param fieldKeys 접수 양식의 템플릿 필드 키(표시 순서)
   * @return 새 초안 ID. 접수가 이미 지워졌거나 경보가 낙상 아님으로 닫혀 만들지 않았으면 null
   * @throws org.springframework.dao.DataIntegrityViolationException 다른 처리가 같은 접수의 초안을 먼저 커밋한 경우
   */
  @Transactional
  public UUID save(
      UUID captureId,
      PatientMatch match,
      FdarExtractionResult extraction,
      List<String> fieldKeys,
      GenerationOutcome outcome) {
    Capture capture = captureRepository.findById(captureId).orElse(null);
    if (capture == null) {
      return null;
    }
    if (dismissedFollowup(capture)) {
      discardService.discardCapture(captureId, DISMISSED_BY);
      return null;
    }
    Draft draft =
        match.isMatched()
            ? Draft.matched(captureId, match.emrPatientId(), match.method(), match.reason())
            : Draft.reviewRequired(captureId, match.reason());
    int attempt = outcome == GenerationOutcome.SKIPPED_NO_MATCH ? 0 : 1;
    var settings = properties.draftGeneration().regeneration();
    Instant next =
        match.isMatched()
                && outcome.retryable()
                && attempt < settings.maxAttempts()
                && extraction.fields().isEmpty()
            ? Instant.now().plus(settings.retryDelay())
            : null;
    draft.recordGeneration(outcome, attempt, next);
    draftRepository.saveAndFlush(draft);
    writeFields(draft, extraction, fieldKeys, false);
    return draft.getId();
  }

  /** 낙상 후속 접수인데 경보가 낙상 아님으로 닫혔는지. 경보 행을 잠가 오경보 정리와 겹치지 않게 한다 */
  private boolean dismissedFollowup(Capture capture) {
    if (capture.getTemplateType() != TemplateType.FALL_FOLLOWUP) {
      return false;
    }
    return alertService
        .lockForFollowup(capture.getAlertId())
        .map(alert -> alert.result() == ConfirmResult.NOT_FALL)
        .orElse(false);
  }

  /** AI 참고값·근거만 교체. 호출자가 초안 잠금을 보장하며 간호사 value/source는 보존한다. */
  void writeFields(
      Draft draft, FdarExtractionResult extraction, List<String> fieldKeys, boolean replace) {
    Map<String, DraftField> stored = new HashMap<>();
    if (replace) {
      for (DraftField field : draftFieldRepository.findByDraftId(draft.getId()))
        stored.put(field.getFieldKey(), field);
      if (!stored.isEmpty()) {
        evidenceRepository.deleteByDraftFieldIdIn(
            stored.values().stream().map(DraftField::getId).toList());
      }
    }

    List<DraftField> fields = new ArrayList<>(fieldKeys.size());
    Map<DraftField, ExtractedField> valued = new HashMap<>();
    for (String key : fieldKeys) {
      ExtractedField extracted = extraction.fields().get(key);
      DraftField field = stored.get(key);
      if (field == null) field = DraftField.empty(draft, key);
      field.regenerate(extracted == null ? null : extracted.value());
      fields.add(field);
      if (extracted != null) valued.put(field, extracted);
    }
    draftFieldRepository.saveAll(fields);

    Map<UUID, Utterance> utterances = utterancesOf(valued.values());
    List<DraftFieldEvidence> evidence = new ArrayList<>();
    for (Map.Entry<DraftField, ExtractedField> entry : valued.entrySet()) {
      for (EvidenceRef ref : entry.getValue().evidence()) {
        evidence.add(
            DraftFieldEvidence.link(
                entry.getKey(), utterances.get(ref.utteranceId()), ref.startMs(), ref.endMs()));
      }
    }
    evidenceRepository.saveAll(evidence);
    evidenceRepository.flush();
  }

  private Map<UUID, Utterance> utterancesOf(Iterable<ExtractedField> fields) {
    Set<UUID> ids = new LinkedHashSet<>();
    for (ExtractedField field : fields) {
      for (EvidenceRef ref : field.evidence()) {
        ids.add(ref.utteranceId());
      }
    }
    Map<UUID, Utterance> byId = new HashMap<>();
    if (!ids.isEmpty()) {
      for (Utterance utterance : utteranceRepository.findAllById(ids)) {
        byId.put(utterance.getId(), utterance);
      }
    }
    return byId;
  }
}
