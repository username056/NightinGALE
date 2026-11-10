package com.ssafy.nightingale.pattern.dto;

/** 판정 한 건으로 BEHAVIOR 경보를 올린 결과. 로그·테스트·개발용 입구 응답이 본다. */
public enum PatternAlertOutcome {
  /** 경보 대상이 아니다. change 가 아니거나(watch·recovered) 판정을 버렸다 */
  NONE,

  /** 새 경보를 만들었다. 병동에 {@code safety.event.created} 가 나갔다 */
  CREATED,

  /** 같은 변화로 이미 만든 경보가 있어 새로 만들지 않았다 */
  DUPLICATE,

  /** 경보 저장이 실패했다. 판정 자체(메모리·{@code pattern.detected})는 그대로 남는다 */
  FAILED
}
