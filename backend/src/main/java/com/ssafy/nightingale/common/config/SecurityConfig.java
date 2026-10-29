package com.ssafy.nightingale.common.config;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import com.ssafy.nightingale.common.security.servicekey.ServiceAccessDeniedHandler;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationEntryPoint;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationFilter;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationToken;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

/**
 * 보안 설정. 세션 없는 REST API 전제라 CSRF·폼 로그인·Basic 인증은 끈다. 체인은 둘이고 먼저 맞는 하나만 실행된다.
 *
 * <ol>
 *   <li>서비스 키 체인({@code /api/internal/**}, 순서 1): AI 서버·재생 도구 같은 내부 서비스가 {@code X-Service-Key} 로
 *       부른다. 모듈이 내놓은 {@link InternalApiRule} 빈을 모아 경로마다 호출 가능한 서비스를 걸고, 규칙에 없는 경로는 막는다. {@code
 *       permit-all} 과 상관없이 항상 키를 검사한다.
 *   <li>사용자 체인(matcher 없음, 마지막): 앞 체인에 걸리지 않은 모든 요청을 받는다. {@code permit-all=true}(local)면 전부 허용하고,
 *       그 외에는 헬스체크와 API 문서만 열고 인증을 요구한다. JWT 필터는 로그인 기능(N1)을 만들 때 {@code nurse} 패키지와 함께 추가한다.
 * </ol>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private static final String INTERNAL_API_PATTERN = InternalApiRule.PREFIX + "/**";

  /** 사용자 체인에서 인증 없이 열어 두는 경로. */
  private static final String[] PUBLIC_PATHS = {
    "/actuator/health",
    "/actuator/health/**",
    "/actuator/info",
    "/v3/api-docs/**",
    "/swagger-ui/**",
    "/swagger-ui.html"
  };

  @Bean
  @Order(1)
  SecurityFilterChain internalApiFilterChain(
      HttpSecurity http,
      NightingaleProperties props,
      ObjectProvider<InternalApiRule> ruleProvider,
      ObjectMapper objectMapper)
      throws Exception {
    Map<String, String> serviceKeys = props.security().serviceKeys();
    List<InternalApiRule> rules = ruleProvider.orderedStream().toList();
    validateRules(rules, serviceKeys.keySet());

    // 필터는 빈으로 만들지 않는다. 빈이면 Spring Boot 가 서블릿 컨테이너에도 등록해 이 체인 밖에서 한 번 더 호출된다.
    ServiceKeyAuthenticationEntryPoint entryPoint =
        new ServiceKeyAuthenticationEntryPoint(objectMapper);
    ServiceKeyAuthenticationFilter serviceKeyFilter =
        new ServiceKeyAuthenticationFilter(
            new ConfiguredServiceKeyAuthenticator(serviceKeys), entryPoint);

    return stateless(http)
        .securityMatcher(INTERNAL_API_PATTERN)
        .cors(cors -> cors.disable()) // 서버 간 호출이라 브라우저 CORS 가 필요 없다
        .addFilterBefore(serviceKeyFilter, UsernamePasswordAuthenticationFilter.class)
        .exceptionHandling(
            exceptions ->
                exceptions
                    .authenticationEntryPoint(entryPoint)
                    .accessDeniedHandler(new ServiceAccessDeniedHandler(objectMapper)))
        .authorizeHttpRequests(
            auth -> {
              for (InternalApiRule rule : rules) {
                auth.requestMatchers(rule.pattern()).hasAnyAuthority(authoritiesOf(rule));
              }
              auth.anyRequest().denyAll();
            })
        .build();
  }

  @Bean
  @ConditionalOnProperty(name = "nightingale.security.permit-all", havingValue = "true")
  SecurityFilterChain permitAllFilterChain(HttpSecurity http) throws Exception {
    return stateless(http)
        .cors(Customizer.withDefaults())
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
        .build();
  }

  @Bean
  @ConditionalOnProperty(
      name = "nightingale.security.permit-all",
      havingValue = "false",
      matchIfMissing = true)
  SecurityFilterChain authenticatedFilterChain(HttpSecurity http) throws Exception {
    return stateless(http)
        .cors(Customizer.withDefaults())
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

  private static HttpSecurity stateless(HttpSecurity http) throws Exception {
    return http.csrf(csrf -> csrf.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .logout(logout -> logout.disable());
  }

  /** 같은 경로를 두 모듈이 선언했거나, 키가 설정되지 않은 서비스를 허용하면 기동을 막는다. */
  private static void validateRules(List<InternalApiRule> rules, Set<String> configuredServices) {
    Set<String> patterns = new HashSet<>();
    for (InternalApiRule rule : rules) {
      if (!patterns.add(rule.pattern())) {
        throw new IllegalStateException("내부 API 규칙 경로가 중복됩니다: " + rule.pattern());
      }
      for (String serviceId : rule.serviceIds()) {
        if (!configuredServices.contains(serviceId)) {
          throw new IllegalStateException(
              rule.pattern() + " 규칙의 " + serviceId + " 서비스 키가 설정되지 않았습니다.");
        }
      }
    }
  }

  private static String[] authoritiesOf(InternalApiRule rule) {
    return rule.serviceIds().stream()
        .map(ServiceKeyAuthenticationToken::authorityOf)
        .sorted()
        .toArray(String[]::new);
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
