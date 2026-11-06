package com.ssafy.nightingale.charting;

/** 초안 상태. 확정 후 EMR 자동 전송을 우선하고, 확실한 전송 실패만 수동 복사를 허용한다. */
public enum DraftStatus {
  DRAFT,
  CONFIRMED,
  SENDING,
  COPIED,
  SENT,
  SEND_FAILED,
  SEND_UNKNOWN
}
