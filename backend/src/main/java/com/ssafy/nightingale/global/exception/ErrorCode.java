package com.ssafy.nightingale.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 오류 응답 본문의 {@code code}. 상수 이름이 그대로 {@code code} 값이 된다.
 *
 * <p>이름은 {@code <영역>_<내용>} 으로 짓고 같은 영역끼리 모아 둔다. 영역은 COMMON(공통), SERVICE(내부 서비스 인증), 이후 도메인 패키지
 * 이름(PATIENT, CHARTING 등)을 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

  // COMMON
  COMMON_INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 작업 중 예상치 못한 오류가 발생했습니다."),

  // SERVICE: 내부 서비스 인증(/api/internal/**)
  SERVICE_KEY_INVALID(HttpStatus.UNAUTHORIZED, "유효한 서비스 키가 필요합니다."),
  SERVICE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "이 서비스가 호출할 수 없는 내부 API 입니다.");

  private final HttpStatus status;
  private final String message;

  /** 응답 본문에 실리는 코드. 상수 이름과 같다. */
  public String getCode() {
    return name();
  }
}
