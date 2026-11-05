package com.ssafy.nightingale.global.exception;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 요청 값 오류를 {@code COMMON_INVALID_REQUEST} 로 돌려준다. Spring 기본 ProblemDetail
 * 처리기(spring.mvc.problemdetails)가 먼저 가져가면 {@code code} 가 빠지므로 우선순위를 가장 높게 둔다.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class RequestValidationExceptionHandler {

  /** DTO 검증 실패. detail 에 첫 번째 이유(DTO 의 message)를 적는다. */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  protected ProblemDetail handleInvalid(MethodArgumentNotValidException exception) {
    FieldError error = exception.getBindingResult().getFieldError();
    return validationFailed(
        error != null && error.getDefaultMessage() != null
            ? error.getDefaultMessage()
            : ErrorCode.COMMON_INVALID_REQUEST.getMessage());
  }

  /** JSON 형식이 틀리거나 enum 에 없는 값(예: shift=EVENING). */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  protected ProblemDetail handleUnreadable(HttpMessageNotReadableException exception) {
    return validationFailed("요청 본문을 읽을 수 없습니다. JSON 형식과 값을 확인하세요.");
  }

  /**
   * 경로·쿼리 값 형식 오류(예: UUID 아닌 경로 값)
   *
   * <ul>
   *   <li>컨트롤러 진입 전 변환 실패. 없으면 전역 {@code Exception} 처리기가 500 으로 반환
   * </ul>
   */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  protected ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
    return validationFailed(exception.getName() + " 형식이 틀렸습니다.");
  }

  /** 필수 쿼리 파라미터 누락. 같은 이유로 500 대신 400 */
  @ExceptionHandler(MissingServletRequestParameterException.class)
  protected ProblemDetail handleMissingParameter(
      MissingServletRequestParameterException exception) {
    return validationFailed(exception.getParameterName() + " 값이 필요합니다.");
  }

  private static ProblemDetail validationFailed(String detail) {
    ErrorCode error = ErrorCode.COMMON_INVALID_REQUEST;
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(error.getStatus(), detail);
    problem.setProperty("code", error.getCode());
    return problem;
  }
}
