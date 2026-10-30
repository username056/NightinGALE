package com.ssafy.nightingale.charting;

/** 초안 상태. DRAFT → CONFIRMED → SENT, EMR 전송이 실패하면 SEND_FAILED(재전송 가능). 확정 후에는 수정할 수 없다. */
public enum DraftStatus {
  DRAFT,
  CONFIRMED,
  SENT,
  SEND_FAILED
}
