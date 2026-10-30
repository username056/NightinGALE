package com.ssafy.nightingale.nurse.domain;

/** 2교대 근무조. 로그인 때 정해 토큰에 넣고 근무 내내 쓴다. 환자 분석용 야간 시간대(22~06시)와는 다른 값이다. */
public enum Shift {
  DAY,
  NIGHT
}
