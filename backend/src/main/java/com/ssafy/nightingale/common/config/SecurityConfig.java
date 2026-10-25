package com.ssafy.nightingale.common.config;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * 보안 뼈대. 세션 없는 REST API 전제라 CSRF·폼 로그인·Basic 인증은 끈다.
 *
 * <p>{@code nightingale.security.permit-all=true}(local 프로파일)면 모든 요청을 허용한다. 그 외에는 헬스체크와 API 문서만 열고
 * 나머지는 인증을 요구한다. JWT 발급·검증 필터는 로그인 기능(N1)을 만들 때 {@code nurse} 패키지와 함께 추가한다.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

  /** 인증 없이 열어 두는 경로. */
  private static final String[] PUBLIC_PATHS = {
    "/actuator/health",
    "/actuator/health/**",
    "/actuator/info",
    "/v3/api-docs/**",
    "/swagger-ui/**",
    "/swagger-ui.html"
  };

  @Bean
  @ConditionalOnProperty(name = "nightingale.security.permit-all", havingValue = "true")
  SecurityFilterChain permitAllFilterChain(HttpSecurity http) throws Exception {
    return common(http).authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
  }

  @Bean
  @ConditionalOnProperty(
      name = "nightingale.security.permit-all",
      havingValue = "false",
      matchIfMissing = true)
  SecurityFilterChain authenticatedFilterChain(HttpSecurity http) throws Exception {
    return common(http)
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(PUBLIC_PATHS)
                    .permitAll()
                    .requestMatchers(HttpMethod.OPTIONS, "/**")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .build();
  }

  private static HttpSecurity common(HttpSecurity http) throws Exception {
    return http.csrf(csrf -> csrf.disable())
        .cors(Customizer.withDefaults())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .logout(logout -> logout.disable());
  }

  /** Spring Boot 가 기본 사용자와 임시 비밀번호를 만들어 로그에 찍는 것을 막는다. 로그인 기능에서 실제 구현으로 교체한다. */
  @Bean
  UserDetailsService userDetailsService() {
    return new InMemoryUserDetailsManager();
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource(NightingaleProperties props) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(props.cors().allowedOrigins());
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
  }
}
