package com.ssafy.nightingale.charting;

/** 초안 확정 전에 간호사에게 보여 주는 비차단 경고. */
public enum DraftWarningCode {
  /** 현재 환자를 제외한 같은 병동 환자 이름이 필드에 포함됨. */
  OTHER_PATIENT_NAME,

  /** EMR 장애로 현재 병동 입원 명단을 읽지 못해 이름 검사를 수행하지 못함. */
  NAME_CHECK_UNAVAILABLE
}
