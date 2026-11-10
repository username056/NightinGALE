package com.ssafy.nightingale.behavior;

/** 판정 항목. 지표 1 보행 속도, 지표 2 활동 반경·총 이동 거리(설계 1절). */
public enum FindingItem {
  GAIT_SPEED("gait_speed", "보행 속도", "m/s"),

  /** 총 이동 거리·회전 반경·연속 보행 거리를 묶어 한 항목으로 본다. 대표값은 하루 이동 거리(m) */
  ACTIVITY_RANGE("activity_range", "활동 범위", "m");

  private final String code;
  private final String label;
  private final String unit;

  FindingItem(String code, String label, String unit) {
    this.code = code;
    this.label = label;
    this.unit = unit;
  }

  /** DB·API 값 */
  public String code() {
    return code;
  }

  /** 카드 문구용 한글 이름 */
  public String label() {
    return label;
  }

  /** 대표값 단위 */
  public String unit() {
    return unit;
  }

  public static FindingItem of(String code) {
    for (FindingItem item : values()) {
      if (item.code.equals(code)) {
        return item;
      }
    }
    throw new IllegalArgumentException("item: " + code);
  }
}
