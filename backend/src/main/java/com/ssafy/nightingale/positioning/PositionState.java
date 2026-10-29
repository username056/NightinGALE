package com.ssafy.nightingale.positioning;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 위치를 믿어도 되는 정도(UWB 개발 계획서 6.2). 판단 숫자 기준은 U5·U8 시험 뒤에 정한다. */
public enum PositionState {
  /** 앵커 3개로 계산했고 잔차·측정 시각 차이가 기준 안이다. */
  @JsonProperty("valid")
  VALID,

  /** 계산은 됐지만 품질이 떨어진다(앵커 2개, 잔차 큼, 시각 차이 큼 등). */
  @JsonProperty("degraded")
  DEGRADED,

  /** 새 측정이 끊겨 마지막 위치를 그대로 보여 주는 중이다. */
  @JsonProperty("stale")
  STALE,

  /** 위치를 모른다. 좌표와 구역이 없다. */
  @JsonProperty("unknown")
  UNKNOWN
}
