package com.ssafy.nightingale.mockemr.common.error;

import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 도메인 오류. ProblemDetail 본문에 {@code code} 를 붙여 보낸다. */
public class MockEmrException extends ErrorResponseException {

  public MockEmrException(ErrorCode code, String detail) {
    super(code.status(), problemDetail(code, detail), null);
  }

  private static ProblemDetail problemDetail(ErrorCode code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
    problem.setProperty(ApiExceptionHandler.CODE, code.name());
    return problem;
  }
}
