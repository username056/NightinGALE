package com.ssafy.nightingale.nurse.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** 로그인 토큰 발급과 토큰 → {@link NurseRef} 변환. 간호사 정보는 토큰에만 담고 DB 에 두지 않는다. */
@Service
public class TokenService {

  /** 발급자. 검증할 때도 이 값인지 본다({@code JwtConfig}). */
  public static final String ISSUER = "nightingale";

  private final JwtEncoder encoder;
  private final Duration ttl;

  public TokenService(JwtEncoder encoder, NightingaleProperties props) {
    this.encoder = encoder;
    this.ttl = props.security().jwt().ttl();
  }

  public IssuedToken issue(NurseRef nurse, Instant now) {
    Instant expiresAt = now.plus(ttl);
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(nurse.staffId())
            .issuedAt(now)
            .expiresAt(expiresAt)
            .claim("name", nurse.name())
            .claim("role", nurse.role())
            .claim("wardId", nurse.wardId())
            .claim("shift", nurse.shift().name())
            .build();
    JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
    String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    return new IssuedToken(value, expiresAt);
  }

  public static NurseRef toNurseRef(Jwt jwt) {
    return new NurseRef(
        jwt.getSubject(),
        jwt.getClaimAsString("name"),
        jwt.getClaimAsString("role"),
        jwt.getClaimAsString("wardId"),
        Shift.valueOf(jwt.getClaimAsString("shift")));
  }

  public record IssuedToken(String value, Instant expiresAt) {}
}
