package com.ssafy.nightingale.common.security.servicekey;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;

/** 내부 서비스의 자격 증명을 검증한다. 이후 HMAC이나 mTLS로 바꿀 때 구현체만 교체하기 위한 경계다. */
public interface ServiceAuthenticator {

  Optional<ServicePrincipal> authenticate(HttpServletRequest request);
}
