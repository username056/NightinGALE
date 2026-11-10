package com.ssafy.nightingale.behavior;

/** 하루 집계의 품질. 위치가 있는 분 수가 {@link MobilityAggregator#MIN_VALID_MINUTES} 미만이면 insufficient. */
public enum MobilityQuality {
  OK("ok"),

  /** 측정이 모자란 날. 기준선·판정에서 빼고, 활동 감소로 읽지 않는다 */
  INSUFFICIENT("insufficient");

  private final String code;

  MobilityQuality(String code) {
    this.code = code;
  }

  /** DB·API 값 */
  public String code() {
    return code;
  }

  /** null 이면 null(아직 안 끝난 세션) */
  public static MobilityQuality ofNullable(String code) {
    return code == null ? null : of(code);
  }

  public static MobilityQuality of(String code) {
    for (MobilityQuality q : values()) {
      if (q.code.equals(code)) {
        return q;
      }
    }
    throw new IllegalArgumentException("quality: " + code);
  }
}
