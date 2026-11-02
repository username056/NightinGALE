package com.ssafy.nightingale.mockemr.common.security;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.error.ErrorCode;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 간호기록 저장(MEMR-05)의 {@code X-API-KEY} 를 확인한다. 목록 조회(GET)는 Mock EMR 화면이 부르므로 확인하지 않는다.
 *
 * <p>컨트롤러보다 먼저 보므로, 키가 없는 요청은 본문이 틀렸어도 400 이 아니라 401 을 받는다. 등록 경로는 {@code WebConfig}.
 */
@Component
public class ApiKeyInterceptor implements HandlerInterceptor {

  public static final String HEADER = "X-API-KEY";

  private final byte[] apiKey;

  public ApiKeyInterceptor(MockEmrProperties properties) {
    String configured = properties.apiKey();
    this.apiKey =
        configured == null || configured.isBlank()
            ? null
            : configured.getBytes(StandardCharsets.UTF_8);
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (HttpMethod.POST.matches(request.getMethod()) && !matches(request.getHeader(HEADER))) {
      throw new MockEmrException(ErrorCode.API_KEY_INVALID, "X-API-KEY 가 없거나 틀렸습니다.");
    }
    return true;
  }

  // 설정된 키가 없으면 어떤 값도 맞지 않는다. 길이와 상관없이 끝까지 비교한다(Staff.passwordMatches 와 같은 방식)
  private boolean matches(String presented) {
    if (apiKey == null || presented == null) {
      return false;
    }
    return MessageDigest.isEqual(apiKey, presented.getBytes(StandardCharsets.UTF_8));
  }
}
