package com.ssafy.nightingale.common.security.servicekey;

import com.ssafy.nightingale.global.exception.ErrorCode;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.ObjectMapper;

/**
 * 키는 맞지만 그 서비스에 허용되지 않은 내부 API 를 부르면 403 ProblemDetail 로 응답한다. 기본 처리기는 {@code sendError} 로 {@code
 * /error} 에 다시 보내는데, 그 경로는 서비스 키 체인 밖이라 응답이 사용자 체인 규칙에 따라 달라지므로 여기서 바로 쓴다.
 */
public final class ServiceAccessDeniedHandler implements AccessDeniedHandler {

  private final ObjectMapper objectMapper;

  public ServiceAccessDeniedHandler(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException, ServletException {
    ProblemDetailWriter.write(response, objectMapper, ErrorCode.SERVICE_ACCESS_DENIED);
  }
}
