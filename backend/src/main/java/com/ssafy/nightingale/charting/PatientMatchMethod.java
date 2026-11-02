package com.ssafy.nightingale.charting;

/** 초안의 환자가 결정된 방법. 자동 결정과 간호사의 정정을 구분해 감사 정보로 남긴다. */
public enum PatientMatchMethod {
  ACTIVE_VISIT,
  TAG_PROXIMITY,
  ALERT_PATIENT,
  MANUAL
}
