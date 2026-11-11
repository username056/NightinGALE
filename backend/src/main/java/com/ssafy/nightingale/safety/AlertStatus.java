package com.ssafy.nightingale.safety;

/**
 * 경보 상태. 낙상은 낙상 후속 기록 초안을 대시보드에서 확정할 때 FALL 로 CLOSED(OPEN 에서 바로, 또는 현장 FALL 확인 뒤 CONFIRMED 에서).
 * NOT_FALL(낙상 계열)·CHECKED(위험 구역 접근)는 현장 확인 요청 안에서 CLOSED 까지 전환한다.
 */
public enum AlertStatus {
  OPEN,
  CONFIRMED,
  CLOSED
}
