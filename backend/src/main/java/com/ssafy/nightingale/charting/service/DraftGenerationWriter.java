package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.FieldSource;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.EvidenceRef;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.ExtractedField;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.domain.DraftFieldEvidence;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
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
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class DraftGenerationWriter {

  private final DraftRepository draftRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final DraftFieldEvidenceRepository evidenceRepository;
  private final UtteranceRepository utteranceRepository;

  /**
   * @param fieldKeys 접수 양식의 템플릿 필드 키(표시 순서)
   * @return 새 초안 ID
   * @throws org.springframework.dao.DataIntegrityViolationException 다른 처리가 같은 접수의 초안을 먼저 커밋한 경우
   */
  @Transactional
  public UUID save(
      UUID captureId, PatientMatch match, FdarExtractionResult extraction, List<String> fieldKeys) {
    Draft draft =
        match.isMatched()
            ? Draft.matched(captureId, match.emrPatientId(), match.method(), match.reason())
            : Draft.reviewRequired(captureId, match.reason());
    draftRepository.saveAndFlush(draft);

    List<DraftField> fields = new ArrayList<>(fieldKeys.size());
    Map<DraftField, ExtractedField> valued = new HashMap<>();
    for (String key : fieldKeys) {
      ExtractedField extracted = extraction.fields().get(key);
      if (extracted == null) {
        fields.add(DraftField.empty(draft, key));
        continue;
      }
      DraftField field = DraftField.valued(draft, key, extracted.value(), FieldSource.LLM);
      fields.add(field);
      valued.put(field, extracted);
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
    return draft.getId();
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
