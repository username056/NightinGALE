package com.ssafy.nightingale.pattern.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 판정에 쓴 데이터의 품질. JSON 값은 소문자다. */
public enum PatternQuality {
  @JsonProperty("ok")
  OK,

  /** 측정 공백이 많아 판정 근거가 약함. 측정 누락을 활동 감소로 읽지 않기 위해 표시한다 */
  @JsonProperty("insufficient")
  INSUFFICIENT
}
