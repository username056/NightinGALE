package com.ssafy.nightingale.mockemr.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyInterceptorTest {

  @Test
  void rightKeyPasses() {
    ApiKeyInterceptor interceptor = interceptor("secret");

    assertThat(interceptor.preHandle(post("secret"), new MockHttpServletResponse(), null)).isTrue();
  }

  @Test
  void getNeedsNoKey() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/emr/nursing-records");

    assertThat(interceptor("secret").preHandle(request, new MockHttpServletResponse(), null))
        .isTrue();
  }

  // 키 설정이 빠지면 빈 헤더가 통과하지 않고 저장을 모두 막는다
  @Test
  void blankConfiguredKeyRejectsEverything() {
    ApiKeyInterceptor interceptor = interceptor(" ");

    assertThatThrownBy(() -> interceptor.preHandle(post(" "), new MockHttpServletResponse(), null))
        .isInstanceOf(MockEmrException.class);
    assertThatThrownBy(() -> interceptor.preHandle(post(null), new MockHttpServletResponse(), null))
        .isInstanceOf(MockEmrException.class);
  }

  private static ApiKeyInterceptor interceptor(String apiKey) {
    return new ApiKeyInterceptor(new MockEmrProperties(null, apiKey));
  }

  private static MockHttpServletRequest post(String key) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/emr/nursing-records");
    if (key != null) {
      request.addHeader(ApiKeyInterceptor.HEADER, key);
    }
    return request;
  }
}
