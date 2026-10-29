package com.ssafy.nightingale.common.security.servicekey;

import com.ssafy.nightingale.global.exception.ErrorCode;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import tools.jackson.databind.ObjectMapper;

/** 서비스 키가 없거나 틀리면 401 ProblemDetail 로 응답한다. */
public final class ServiceKeyAuthenticationEntryPoint implements AuthenticationEntryPoint {

  private final ObjectMapper objectMapper;

  public ServiceKeyAuthenticationEntryPoint(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authenticationException)
      throws IOException, ServletException {
    response.setHeader("WWW-Authenticate", "ServiceKey");
    ProblemDetailWriter.write(response, objectMapper, ErrorCode.SERVICE_KEY_INVALID);
  }
}
