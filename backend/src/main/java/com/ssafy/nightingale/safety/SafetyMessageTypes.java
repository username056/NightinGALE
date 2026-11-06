package com.ssafy.nightingale.safety;

/**
 * 경보 쪽 실시간 메시지 종류. 이름 규칙은 {@link com.ssafy.nightingale.realtime.MessageTypes} 와 같은 {@code 영역.동작}
 */
public final class SafetyMessageTypes {

  /** 경보 새로 생김. payload 는 {@link com.ssafy.nightingale.safety.dto.SafetyEventPayload} */
  public static final String SAFETY_EVENT_CREATED = "safety.event.created";

  /** 경보 상태 바뀜(현장 확인·종료). payload 는 {@link com.ssafy.nightingale.safety.dto.SafetyEventPayload} */
  public static final String SAFETY_EVENT_UPDATED = "safety.event.updated";

  private SafetyMessageTypes() {}
}
