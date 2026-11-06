package com.ssafy.nightingale.positioning;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 환자 감시 상태(POS-07). 값은 웹 대시보드 {@code frontend/src/api/types.ts} 의 {@code MonitoringStatus} 와 같다.
 */
public enum MonitoringStatus {
  /** 위치를 잡고 있어 낙상·이탈을 볼 수 있다. */
  @JsonProperty("monitoring")
  MONITORING,

  /** 위치를 못 잡거나 태그가 없어 그 환자를 보지 못하는 중이다. 카드에 이유와 지속 시간을 보인다. */
  @JsonProperty("not_monitoring")
  NOT_MONITORING
}
