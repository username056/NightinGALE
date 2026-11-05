package com.ssafy.nightingale.charting.ai;

/** FDAR 추출 전체 실패 유형. 모든 유형에서 자동 재시도 없음(원인이 일시적일 수 있는 유형 포함) */
public enum FdarExtractionFailure {
  /** 매칭은 됐으나 마스킹할 환자 이름을 확보하지 못함(EMR 조회 실패 등). 원문 미전송 */
  PRIVACY_CONTEXT_UNAVAILABLE,
  /** 요청 제한시간(spring.ai.openai.timeout) 안에 응답 없음 */
  TIMEOUT,
  /** 400·401·403 등 요청·인증·설정 오류. 설정 수정 필요 */
  CONFIG_ERROR,
  /** 429 */
  RATE_LIMITED,
  /** 네트워크 오류 또는 5xx */
  UNAVAILABLE,
  /** JSON 파싱 실패 또는 응답 구조 오류 */
  INVALID_RESPONSE
}
