package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingProperties;
import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 환자 교정과 재생성 예약을 함께 커밋한다. EMR 확인·큐 제출은 이 트랜잭션 밖에서 한다. */
@Component
@RequiredArgsConstructor
public class DraftPatientWriter {
  private final DraftRepository drafts;
  private final DraftFieldRepository fields;
  private final DraftFieldEvidenceRepository evidence;
  private final ChartingProperties properties;

  @Transactional
  public boolean assign(UUID id, int version, String patientId, Instant now) {
    Draft draft =
        drafts
            .lockById(id)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    if (draft.getStatus() != DraftStatus.DRAFT)
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    if (draft.getVersion() != version)
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_VERSION_CONFLICT);
    boolean changed = !Objects.equals(draft.getEmrPatientId(), patientId);
    if (changed) {
      var stored = fields.findByDraftId(id);
      for (var field : stored) field.regenerate(null);
      if (!stored.isEmpty()) {
        evidence.deleteByDraftFieldIdIn(stored.stream().map(DraftField::getId).toList());
      }
    }
    draft.assignPatient(patientId);
    draft.touch(now);
    if (changed) {
      draft.invalidateGeneration();
      // 기존 outcome NULL 행도 새 환자 맥락에서는 첫 AI 생성을 시작한다.
      draft.recordGeneration(GenerationOutcome.SKIPPED_NO_MATCH, 0, now);
    }
    // 같은 환자의 재선택은 시도 횟수·예약 시각·AI revision을 그대로 보존한다.
    boolean scheduled =
        DraftRegenerationPolicy.due(
            draft,
            fields.findByDraftId(id),
            properties.draftGeneration().regeneration().maxAttempts(),
            now);
    drafts.flush();
    return scheduled;
  }
}
