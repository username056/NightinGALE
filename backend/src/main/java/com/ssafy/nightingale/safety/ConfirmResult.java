package com.ssafy.nightingale.safety;

/**
 * 경보 현장 확인 결과. 경보 종류마다 받는 값이 다르다({@link AlertType#accepts}). 낙상 계열은 {@link #FALL}·{@link
 * #NOT_FALL}, 위험 구역 접근(과 예전 패턴 변화) 경보는 {@link #CHECKED} 만 받는다. 위험 구역 경보 기록에 "낙상 아님"이 남아 낙상 판정 라벨과
 * 섞이지 않게 나눈다.
 */
public enum ConfirmResult {
  /** 낙상 맞음. CONFIRMED 로 두고 낙상 후속 기록을 확정할 때 닫는다 */
  FALL,

  /** 낙상 아님(오경보). 확인과 함께 바로 닫는다 */
  NOT_FALL,

  /** 확인함. 낙상이 아닌 경보(위험 구역 접근)를 확인한다. 확인과 함께 바로 닫는다 */
  CHECKED
}
