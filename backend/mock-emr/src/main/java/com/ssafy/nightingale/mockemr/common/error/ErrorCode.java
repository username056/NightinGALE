package com.ssafy.nightingale.mockemr.common.error;

import org.springframework.http.HttpStatus;

/** 오류 응답의 {@code code}. 이름과 상태는 API 명세 "에러 코드"와 같다. */
public enum ErrorCode {
  VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
  LOGIN_FAILED(HttpStatus.UNAUTHORIZED),
  API_KEY_INVALID(HttpStatus.UNAUTHORIZED),
  PATIENT_NOT_FOUND(HttpStatus.NOT_FOUND),
  EXTERNAL_ID_CONFLICT(HttpStatus.CONFLICT);

  private final HttpStatus status;

  ErrorCode(HttpStatus status) {
    this.status = status;
  }

  public HttpStatus status() {
    return status;
  }
}
