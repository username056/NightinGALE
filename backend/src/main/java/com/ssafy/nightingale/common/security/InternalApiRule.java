package com.ssafy.nightingale.common.security;

import java.util.Set;

/**
 * 내부 API(서비스 키 체인) 경로 하나와 그 경로를 호출할 수 있는 서비스 목록.
 *
 * <p>각 모듈은 자기 내부 API 규칙을 이 타입의 빈으로 내놓고, {@code SecurityConfig} 가 전부 모아 서비스 키 체인에 넣는다. 모듈 규칙을 {@code
 * Customizer<HttpSecurity>} 빈으로 내놓지 않는다. 그 빈은 모든 체인에 적용되어 사용자 체인에도 섞여 들어간다.
 *
 * @param pattern {@value #PREFIX} 아래 경로 패턴. 예) {@code /api/internal/dev/**}
 * @param serviceIds 호출을 허용할 서비스 ID. {@code nightingale.security.service-keys} 의 키와 같아야 한다
 */
public record InternalApiRule(String pattern, Set<String> serviceIds) {

  /** 서비스 키 체인이 맡는 경로 접두사. */
  public static final String PREFIX = "/api/internal";

  public InternalApiRule {
    if (pattern == null || !pattern.startsWith(PREFIX + "/")) {
      throw new IllegalArgumentException("내부 API 규칙은 " + PREFIX + "/ 아래 경로여야 합니다: " + pattern);
    }
    if (serviceIds == null || serviceIds.isEmpty()) {
      throw new IllegalArgumentException(pattern + " 규칙에 허용할 서비스가 없습니다.");
    }
    serviceIds = Set.copyOf(serviceIds);
  }

  public static InternalApiRule of(String pattern, String... serviceIds) {
    return new InternalApiRule(pattern, Set.of(serviceIds));
  }
}
