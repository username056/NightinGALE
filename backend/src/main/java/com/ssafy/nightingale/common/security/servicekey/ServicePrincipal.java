package com.ssafy.nightingale.common.security.servicekey;

import java.security.Principal;

/** 검증된 내부 서비스의 신원. 컨트롤러와 비즈니스 로직은 실제 인증 방식 대신 이 신원만 사용한다. */
public record ServicePrincipal(String serviceId) implements Principal {

  @Override
  public String getName() {
    return serviceId;
  }
}
