package com.ssafy.nightingale.safety;

/** 경보 유형. */
public enum AlertType {
  FALL,
  FALL_SUSPECT,

  /** 이상행동 패턴 변화(BHV-02). 이상행동 판정이 change 일 때 pattern 모듈이 만든다. 태그·감지 기기 없이 환자 기준 */
  BEHAVIOR,

  /** 이탈 접근(위험 구역 출입문 접근 반경 안, 웹 kind exit_approach). approach 모듈이 만든다 */
  EXIT_APPROACH
}
