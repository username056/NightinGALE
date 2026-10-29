package com.ssafy.nightingale.common.security.servicekey;

import com.ssafy.nightingale.global.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.ObjectMapper;

/** 보안 필터 단계(컨트롤러 밖)의 실패를 {@code GlobalExceptionHandler} 와 같은 ProblemDetail 형식으로 쓴다. */
final class ProblemDetailWriter {

  private ProblemDetailWriter() {}

  static void write(HttpServletResponse response, ObjectMapper objectMapper, ErrorCode errorCode)
      throws IOException {
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(errorCode.getStatus(), errorCode.getMessage());
    problem.setTitle(errorCode.getStatus().getReasonPhrase());
    problem.setProperty("code", errorCode.getCode());

    response.setStatus(errorCode.getStatus().value());
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getOutputStream(), problem);
  }
}
