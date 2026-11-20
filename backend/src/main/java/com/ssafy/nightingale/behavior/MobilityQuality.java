package com.ssafy.nightingale.behavior;

/** 하루 집계의 품질. 위치가 하나도 없는 날이면 insufficient. 위치가 있는 시간(분)은 조건이 아니다. */
public enum MobilityQuality {
  OK("ok"),

  /** 위치가 없는 날(또는 개발용 API 로 그렇게 넣은 날). 기준선·판정에서 빼고, 활동 감소로 읽지 않는다 */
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
