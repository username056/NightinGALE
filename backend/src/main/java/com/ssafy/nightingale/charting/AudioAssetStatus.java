package com.ssafy.nightingale.charting;

/** RustFS 음성 자산 업로드 상태. READY인 자산만 Capture에 연결할 수 있다. */
public enum AudioAssetStatus {
  UPLOAD_PENDING,
  READY,
  FAILED,
  DELETED
}
