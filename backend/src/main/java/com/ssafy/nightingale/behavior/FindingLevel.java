package com.ssafy.nightingale.behavior;

/** 판정 수준(설계 4.5). change 만 BEHAVIOR 경보를 만든다. */
public enum FindingLevel {
  /** 주의. 누적 변화가 작음(R2 0.05). 환자 화면에 표시 */
  WATCH("watch"),

  /** 변화. 급변(R1)·누적(R2 0.10)·추세(R3) 중 하나. 경보 */
  CHANGE("change"),

  /** 기준선 안으로 돌아옴. 열려 있던 변화를 닫는 하루 1건 */
  RECOVERED("recovered");

  private final String code;

  FindingLevel(String code) {
    this.code = code;
  }

  /** DB·API 값 */
  public String code() {
    return code;
  }

  public static FindingLevel of(String code) {
    for (FindingLevel level : values()) {
      if (level.code.equals(code)) {
        return level;
      }
    }
    throw new IllegalArgumentException("level: " + code);
  }
}
