package com.ssafy.nightingale.emr.client;

/** 간호기록 저장 실패 종류. 초안의 {@code send_error} 에 이름 그대로 남음 */
public enum NursingRecordSendError {
  /** 400. 본문 검증 실패 */
  VALIDATION_FAILED,
  /** 401·403. API 키 설정 오류 */
  AUTH_FAILED,
  /** 404. EMR 에 없는 환자 */
  PATIENT_NOT_FOUND,
  /** 408 */
  REQUEST_TIMEOUT,
  /** 409. 같은 externalId 로 다른 환자 기록이 이미 저장됨 */
  EXTERNAL_ID_CONFLICT,
  /** 429 */
  RATE_LIMITED,
  /** 위에 없는 4xx */
  CLIENT_ERROR,
  /** 5xx */
  SERVER_ERROR,
  /** 2xx 인데 본문을 읽지 못했거나 recordId 가 비었음, 또는 예상하지 못한 응답 코드 */
  INVALID_RESPONSE,
  /** 요청을 보내기 전 연결 거부. 미저장 확실, 재시도 */
  CONNECTION_REFUSED,
  /** 주소를 찾지 못함. 미저장 확실, 재시도 */
  DNS_FAILURE,
  /** TLS handshake 실패 */
  TLS_FAILURE,
  /** 연결·읽기 시간 초과. 보냈는지 알 수 없음 */
  TIMEOUT,
  /** 연결이 끊기는 등 그 밖의 입출력 오류. 보냈는지 알 수 없음 */
  NETWORK_ERROR,
  /** 확정 초안을 EMR 요청 본문으로 만들지 못함. EMR 은 호출하지 않음 */
  PAYLOAD_UNAVAILABLE,
  /** 분류하지 못한 예외. 보냈는지 알 수 없음 */
  UNEXPECTED,
  /** 시도 상한에 닿아 더 보내지 않음 */
  MAX_ATTEMPTS,
  /** EMR 이 준 recordId 가 이미 다른 초안의 기록. EMR 응답을 믿을 수 없어 저장 여부 불명 */
  DUPLICATE_RECORD_ID
}
