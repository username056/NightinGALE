package com.ssafy.nightingale.charting;

import java.time.Instant;

/** 화면용 생성 상태. 예약 대기·실행 중을 GENERATING으로 묶는다. */
public enum GenerationState {
  READY,
  WAITING_PATIENT,
  GENERATING,
  FAILED;

  public static GenerationState of(
      PatientMatchStatus match, GenerationOutcome outcome, Instant next, boolean hasValues) {
    if (match == PatientMatchStatus.REVIEW_REQUIRED) return WAITING_PATIENT;
    if (hasValues || outcome == null || outcome == GenerationOutcome.SUCCEEDED) return READY;
    return next != null ? GENERATING : FAILED;
  }
}
