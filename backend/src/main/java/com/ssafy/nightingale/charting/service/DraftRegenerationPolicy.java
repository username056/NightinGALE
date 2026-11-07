package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import java.time.Instant;
import java.util.List;

/** AI 참고본의 재시도 조건. 간호사 작성값·편집 version은 판단에 사용하지 않는다. */
final class DraftRegenerationPolicy {
  private DraftRegenerationPolicy() {}

  static boolean canSchedule(Draft draft, List<DraftField> fields, int maxAttempts) {
    return draft.getStatus() == DraftStatus.DRAFT
        && draft.getPatientMatchStatus() == PatientMatchStatus.MATCHED
        && draft.getGenerationOutcome() != null
        && draft.getGenerationOutcome().retryable()
        && draft.getGenerationAttempt() < maxAttempts
        && fields.stream()
            .noneMatch(f -> f.getInitialValue() != null && !f.getInitialValue().isBlank());
  }

  static boolean due(Draft draft, List<DraftField> fields, int maxAttempts, Instant now) {
    return canSchedule(draft, fields, maxAttempts)
        && draft.getNextGenerationAt() != null
        && !draft.getNextGenerationAt().isAfter(now);
  }
}
