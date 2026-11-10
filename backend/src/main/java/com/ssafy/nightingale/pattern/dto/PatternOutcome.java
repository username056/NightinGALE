package com.ssafy.nightingale.pattern.dto;

/** 판정 한 건을 받은 결과. 로그·테스트·개발용 입구 응답이 본다. */
public enum PatternOutcome {
  /** 메모리에 넣고 환자 병동에 {@code pattern.detected} 로 보냈다 */
  PUBLISHED,

  /** 메모리에는 넣었지만 보내다 실패했다. 스냅샷에는 실린다 */
  STORED,

  /** EMR 에 없는 환자라 버렸다 */
  DROPPED_UNKNOWN_PATIENT,

  /** 퇴원했거나 병동이 없는 환자라 보낼 통로가 없어 버렸다 */
  DROPPED_NOT_ADMITTED,

  /** EMR 이 응답하지 않아 환자 병동을 알 수 없어 버렸다 */
  FAILED
}
