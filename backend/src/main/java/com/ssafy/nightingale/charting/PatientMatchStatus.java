package com.ssafy.nightingale.charting;

/** 환자 결합 상태. REVIEW_REQUIRED 상태에서는 간호사가 환자를 고르기 전까지 확정할 수 없다. */
public enum PatientMatchStatus {
  MATCHED,
  REVIEW_REQUIRED
}
