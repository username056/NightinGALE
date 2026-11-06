package com.ssafy.nightingale.positioning;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 감시 안 됨의 이유(POS-07). 값은 웹 대시보드 {@code MonitoringReason} 과 같다. 감시 중이면 이유가 없다(null). */
public enum MonitoringReason {
  /** 태그는 달았는데 위치가 unknown 이거나(30초 미수신) 서버가 뜬 뒤 한 번도 오지 않았다. */
  @JsonProperty("position_unknown")
  POSITION_UNKNOWN,

  /** 환자에게 연결된 태그가 없다. */
  @JsonProperty("tag_unlinked")
  TAG_UNLINKED,

  /** 판단할 데이터가 부족하다. 이상 탐지(BHV) 설계가 정해지면 쓴다. 지금은 내지 않는다. */
  @JsonProperty("insufficient_data")
  INSUFFICIENT_DATA
}
