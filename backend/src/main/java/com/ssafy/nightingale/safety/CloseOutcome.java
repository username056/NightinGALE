package com.ssafy.nightingale.safety;

/** 낙상 후처리 확정이 경보 종료를 요청한 결과. 오류 코드는 호출 도메인이 매핑한다. */
public enum CloseOutcome {
  CLOSED_NOW,
  ALREADY_CLOSED,
  NOT_FALL,
  NOT_CONFIRMED,
  PATIENT_MISMATCH,
  NOT_FOUND
}
