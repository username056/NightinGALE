package com.ssafy.nightingale.pattern.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 판정 단계. JSON 값은 웹 대시보드와 같은 소문자다. */
public enum PatternLevel {
  /** 주의. 경보는 없고 카드에 문구만 보인다 */
  @JsonProperty("watch")
  WATCH,

  /** 변화. 경보는 없고 카드에 문구만 보인다(2026-11-10 결정: 경보는 위험 구역 접근만) */
  @JsonProperty("change")
  CHANGE,

  /** 회복. 평소 범위로 돌아옴. 서버가 받은 날만 스냅샷에 싣는다 */
  @JsonProperty("recovered")
  RECOVERED
}
