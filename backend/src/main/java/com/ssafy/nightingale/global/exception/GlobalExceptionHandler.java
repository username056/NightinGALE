package com.ssafy.nightingale.global.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(BusinessException.class)
  protected ProblemDetail handleBusinessException(BusinessException exception) {
    ProblemDetail problem = createProblemDetail(exception.getErrorCode());
    if (exception.getDetail() != null) {
      problem.setProperty("details", exception.getDetail());
    }
    return problem;
  }

  @ExceptionHandler(Exception.class)
  protected ProblemDetail handleUnexpectedException(Exception exception) {
    log.error("Unhandled internal server error", exception);
    return createProblemDetail(ErrorCode.COMMON_INTERNAL_SERVER_ERROR);
  }

  private ProblemDetail createProblemDetail(ErrorCode errorCode) {
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(errorCode.getStatus(), errorCode.getMessage());
    problem.setProperty("code", errorCode.getCode());
    return problem;
  }
}
