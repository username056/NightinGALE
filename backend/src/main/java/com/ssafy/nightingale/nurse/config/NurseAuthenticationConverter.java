package com.ssafy.nightingale.nurse.config;

import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** 검증된 토큰을 {@link NurseRef} 주체로 바꾼다. 권한은 {@code ROLE_<EMR 역할>}. */
@Component
public class NurseAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    NurseRef nurse = TokenService.toNurseRef(jwt);
    return UsernamePasswordAuthenticationToken.authenticated(
        nurse, jwt, List.of(new SimpleGrantedAuthority("ROLE_" + nurse.role())));
  }
}
