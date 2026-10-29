package com.ssafy.nightingale.common.security.servicekey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

/** 필터 단독 동작. 어떤 경로가 이 필터를 지나는지는 서비스 키 체인의 securityMatcher 가 정하므로 여기서 다루지 않는다. */
class ServiceKeyAuthenticationFilterTest {

  private static final String FALL_AI_KEY = "fall-ai-secret";
  private static final String REPLAY_KEY = "replay-secret";

  private final ServiceKeyAuthenticationFilter filter =
      new ServiceKeyAuthenticationFilter(
          new ConfiguredServiceKeyAuthenticator(
              Map.of(ServiceIds.FALL_AI, FALL_AI_KEY, ServiceIds.REPLAY, REPLAY_KEY)),
          new ServiceKeyAuthenticationEntryPoint(JsonMapper.builder().build()));

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void validKeyAuthenticatesWithThatServicesAuthorityOnly() throws Exception {
    MockHttpServletRequest request = request(FALL_AI_KEY);
    AtomicBoolean continued = new AtomicBoolean();

    filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> continued.set(true));

    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    assertThat(continued).isTrue();
    assertThat(authentication.getName()).isEqualTo(ServiceIds.FALL_AI);
    assertThat(authentication.getAuthorities())
        .extracting(GrantedAuthority::getAuthority)
        .containsExactly("SERVICE_FALL_AI");
  }

  @Test
  void aDifferentKeyProducesADifferentServiceIdentity() throws Exception {
    filter.doFilter(request(REPLAY_KEY), new MockHttpServletResponse(), (req, res) -> {});

    assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
        .extracting(GrantedAuthority::getAuthority)
        .containsExactly("SERVICE_REPLAY");
  }

  @Test
  void invalidKeyReturnsProblemDetailWithoutContinuing() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean continued = new AtomicBoolean();

    filter.doFilter(request("wrong-key"), response, (req, res) -> continued.set(true));

    assertThat(continued).isFalse();
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("ServiceKey");
    assertThat(response.getContentType()).startsWith("application/problem+json");
    assertThat(response.getContentAsString()).contains("SERVICE_KEY_INVALID");
  }

  @Test
  void missingKeyReturnsUnauthorized() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request(null), response, (req, res) -> {});

    assertThat(response.getStatus()).isEqualTo(401);
  }

  @Test
  void duplicateKeysAreRejectedAtStartup() {
    assertThatThrownBy(
            () ->
                new ConfiguredServiceKeyAuthenticator(
                    Map.of(ServiceIds.FALL_AI, "same-key", ServiceIds.REPLAY, "same-key")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("동일한 서비스 키");
  }

  private static MockHttpServletRequest request(String serviceKey) {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/api/internal/dev/wards/ward-1/positions");
    if (serviceKey != null) {
      request.addHeader(ConfiguredServiceKeyAuthenticator.SERVICE_KEY_HEADER, serviceKey);
    }
    return request;
  }
}
