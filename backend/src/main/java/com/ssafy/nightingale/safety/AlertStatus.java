package com.ssafy.nightingale.safety;

/** 경보 상태. OPEN → CONFIRMED(현장 확인) → CLOSED. CLOSED 전환 기준은 미정(ERD CH-7). */
public enum AlertStatus {
  OPEN,
  CONFIRMED,
  CLOSED
}
