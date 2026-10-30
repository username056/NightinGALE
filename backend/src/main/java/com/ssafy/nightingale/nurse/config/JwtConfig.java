package com.ssafy.nightingale.nurse.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * 로그인 토큰 서명·검증(HS256). 서버가 하나라 대칭 키 하나로 발급과 검증을 같이 한다.
 *
 * <p>검증은 서명·만료에 더해 발급자와 {@code NurseRef} 로 바꿀 값(sub, name, role, wardId, shift)까지 본다. 여기서 걸러야 값이 빠진
 * 토큰이 변환 단계에서 500 이 되지 않고 REST·실시간 연결 모두 401 이 된다.
 */
@Configuration
public class JwtConfig {

  /** HS256 은 256비트(32바이트) 이상 키가 필요하다. */
  private static final int MIN_SECRET_BYTES = 32;

  /** 비어 있으면 안 되는 문자열 claim. {@code TokenService.issue} 가 넣는 값과 같다. */
  private static final List<String> REQUIRED_CLAIMS =
      List.of(JwtClaimNames.SUB, "name", "role", "wardId");

  @Bean
  JwtEncoder jwtEncoder(NightingaleProperties props) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(secretKey(props)));
  }

  @Bean
  JwtDecoder jwtDecoder(NightingaleProperties props) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withSecretKey(secretKey(props)).macAlgorithm(MacAlgorithm.HS256).build();
    decoder.setJwtValidator(validator());
    return decoder;
  }

  /** 만료·발급자(기본) + 필수 claim + 근무조 값. */
  private static OAuth2TokenValidator<Jwt> validator() {
    List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
    validators.add(JwtValidators.createDefaultWithIssuer(TokenService.ISSUER));
    for (String claim : REQUIRED_CLAIMS) {
      validators.add(
          new JwtClaimValidator<String>(claim, value -> value != null && !value.isBlank()));
    }
    validators.add(
        new JwtClaimValidator<String>(
            "shift",
            value -> Arrays.stream(Shift.values()).anyMatch(shift -> shift.name().equals(value))));
    return new DelegatingOAuth2TokenValidator<>(validators);
  }

  private static SecretKey secretKey(NightingaleProperties props) {
    String secret = props.security().jwt().secret();
    byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < MIN_SECRET_BYTES) {
      throw new IllegalStateException(
          "nightingale.security.jwt.secret(JWT_SECRET)은 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다.");
    }
    return new SecretKeySpec(bytes, "HmacSHA256");
  }
}
