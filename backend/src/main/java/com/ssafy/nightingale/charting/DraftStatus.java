package com.ssafy.nightingale.charting;

/** 초안 상태. MVP는 DRAFT → CONFIRMED → COPIED, 직접 EMR 연동 시 SENT/SEND_FAILED를 사용한다. */
public enum DraftStatus {
  DRAFT,
  CONFIRMED,
  COPIED,
  SENT,
  SEND_FAILED
}
