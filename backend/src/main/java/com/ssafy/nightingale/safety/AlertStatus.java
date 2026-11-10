package com.ssafy.nightingale.safety;

/** 경보 상태. FALL은 OPEN → CONFIRMED → CLOSED, NOT_FALL은 확인 요청 안에서 CLOSED까지 전환한다. */
public enum AlertStatus {
  OPEN,
  CONFIRMED,
  CLOSED
}
