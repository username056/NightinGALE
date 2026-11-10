package com.ssafy.nightingale.pattern.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 이상행동 판정 항목. JSON 값은 웹 대시보드와 같은 소문자다. */
public enum PatternItem {
  /** 보행 속도(m/s) */
  @JsonProperty("gait_speed")
  GAIT_SPEED("보행 속도"),

  /** 활동 반경. 총 이동 거리·회전 반경·연속 보행 거리를 한 항목으로 본다. 어느 값이 걸렸는지는 summary 문장에 적는다 */
  @JsonProperty("activity_range")
  ACTIVITY_RANGE("활동 반경");

  private final String label;

  PatternItem(String label) {
    this.label = label;
  }

  /** 카드 문구에 쓰는 기본 이름 */
  public String label() {
    return label;
  }
}
