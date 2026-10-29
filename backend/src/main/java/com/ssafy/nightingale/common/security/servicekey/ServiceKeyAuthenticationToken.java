package com.ssafy.nightingale.common.security.servicekey;

import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * 서비스 키 검증을 마친 내부 서비스의 Spring Security 인증 객체. 권한은 서비스마다 하나({@code SERVICE_<서비스 ID>})라서 경로별로 호출 가능한
 * 서비스를 나눌 수 있다.
 */
public final class ServiceKeyAuthenticationToken extends AbstractAuthenticationToken {

  public static final String AUTHORITY_PREFIX = "SERVICE_";

  private final ServicePrincipal principal;

  public ServiceKeyAuthenticationToken(ServicePrincipal principal) {
    super(List.of(new SimpleGrantedAuthority(authorityOf(principal.serviceId()))));
    this.principal = principal;
    setAuthenticated(true);
  }

  /** 서비스 ID 에 대응하는 권한 이름. 예) {@code FALL_AI} → {@code SERVICE_FALL_AI} */
  public static String authorityOf(String serviceId) {
    return AUTHORITY_PREFIX + serviceId;
  }

  @Override
  public Object getCredentials() {
    return null;
  }

  @Override
  public ServicePrincipal getPrincipal() {
    return principal;
  }
}
