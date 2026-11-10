package com.ssafy.nightingale.pattern.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 판정 단계. JSON 값은 웹 대시보드와 같은 소문자다. */
public enum PatternLevel {
  /** 주의. 경보는 없고 카드에 문구만 보인다 */
  @JsonProperty("watch")
  WATCH,

  /** 변화. 카드 문구와 함께 BEHAVIOR 경보가 따로 생긴다(경보는 판정 모듈 쪽) */
  @JsonProperty("change")
  CHANGE,

  /** 회복. 평소 범위로 돌아옴. 서버가 받은 날만 스냅샷에 싣는다 */
  @JsonProperty("recovered")
  RECOVERED
}
