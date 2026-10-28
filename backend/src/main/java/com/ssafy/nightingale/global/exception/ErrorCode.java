package com.ssafy.nightingale.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
  INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR,
      "COMMON_INTERNAL_SERVER_ERROR",
      "서버 작업 중 예상치 못한 오류가 발생했습니다.");

  private final HttpStatus status;
  private final String code;
  private final String message;
}
