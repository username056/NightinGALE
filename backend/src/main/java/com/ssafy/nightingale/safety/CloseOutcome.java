package com.ssafy.nightingale.safety;

/** 낙상 후처리 확정이 경보 종료를 요청한 결과. 오류 코드는 호출 도메인이 매핑한다. */
public enum CloseOutcome {
  CLOSED_NOW,
  ALREADY_CLOSED,
  NOT_FALL,
  NOT_CONFIRMED,
  PATIENT_MISMATCH,
  /** 낙상 계열이 아닌 경보(이상행동·이탈 접근) */
  NOT_FALL_TYPE,
  NOT_FOUND
}
