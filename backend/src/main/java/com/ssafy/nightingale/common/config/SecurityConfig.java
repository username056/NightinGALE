package com.ssafy.nightingale.common.config;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.common.security.servicekey.ConfiguredServiceKeyAuthenticator;
import com.ssafy.nightingale.common.security.servicekey.ServiceAccessDeniedHandler;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationEntryPoint;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationFilter;
import com.ssafy.nightingale.common.security.servicekey.ServiceKeyAuthenticationToken;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.config.NurseAuthenticationConverter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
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
 *       permit-all} 과 상관없이 항상 키를 검사한다. 로그인 토큰은 보지 않는다.
 *   <li>사용자 체인(matcher 없음, 마지막): 앞 체인에 걸리지 않은 모든 요청을 받는다. 사람 인증은 {@code Authorization: Bearer}
 *       토큰(로그인 API-01 이 발급, {@code nurse} 패키지)이다. {@code permit-all=true}(local)면 전부 허용하되 토큰이 오면
 *       검증해서 주체를 채운다. 그 외에는 헬스체크·API 문서·로그인만 열고 인증을 요구한다. 실시간 연결({@code /ws/**})은 여기서 열고 {@code
 *       realtime.WardHandshakeInterceptor} 가 토큰을 확인한다.
 * </ol>
 *
 * <p>역할이 정해진 API({@code POST /api/captures}, {@code GET /api/captures/{id}/draft}, 초안 API, 직접 작성
 * 간호기록, 경보 현장 확인, 음성 업로드·재생은 NURSE, 병동 배치 등록·설정값 변경은 HEAD_NURSE)는 사용자 체인 두 개 모두에서 검사한다. {@code
 * permit-all} 이어도 토큰 없이는 401, 다른 역할은 403 이고, 본문 검증(400)보다 먼저 판정한다.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private static final String INTERNAL_API_PATTERN = InternalApiRule.PREFIX + "/**";

  private static final String LOGIN_PATH = "/api/auth/login";

  /** CHT-01 구술 접수. 간호사(NURSE)만 부른다. */
  private static final String CAPTURES_PATH = "/api/captures";

  /** CHT 접수로 초안 찾기(S15P31C101-595). 간호사(NURSE)만. 접수 경로는 POST 만 걸려 있어 GET 을 따로 둠 */
  private static final String CAPTURE_DRAFT_PATH = "/api/captures/*/draft";

  /** 서버 처리 접수(B) 요청·상태. 간호사(NURSE)만 */
  private static final String SERVER_CAPTURE_PATH = "/api/captures/server-jobs";

  private static final String SERVER_CAPTURE_JOB_PATH = "/api/captures/server-jobs/*";

  /** 초안 목록·조회·수정·확정·복사·다시 보내기. 간호사(NURSE)만. {@code /**} 가 목록 경로 {@code /api/drafts} 도 포함 */
  private static final String DRAFTS_PATH = "/api/drafts/**";

  /** 초안 없이 직접 작성한 간호기록을 EMR에 전달한다. 간호사(NURSE)만. */
  private static final String MANUAL_NURSING_RECORD_PATH = "/api/nursing-records";

  /**
   * CHT-01 원본 음성 업로드 발급·완료. 간호사(NURSE)만
   *
   * <ul>
   *   <li>발급·완료·서버 STT(전사). 재생은 {@link #AUDIO_PLAYBACK_PATH}
   * </ul>
   */
  private static final String[] AUDIO_UPLOAD_PATHS = {
    "/api/audio-assets", "/api/audio-assets/*/complete", "/api/audio-assets/*/transcription"
  };

  /**
   * 원본 음성 재생 URL. 간호사(NURSE)만
   *
   * <ul>
   *   <li>초안 조회({@link #DRAFTS_PATH})와 같은 역할. 수간호사 허용은 초안 조회와 같이 결정
   * </ul>
   */
  private static final String AUDIO_PLAYBACK_PATH = "/api/audio-assets/*/playback";

  /** VIS-01 방문 시작·종료. 간호사(NURSE)만. 종료는 컨트롤러가 본인 방문인지 다시 본다 */
  private static final String[] VISIT_PATHS = {"/api/visits", "/api/visits/*/end"};

  /** ALM-04 경보 현장 확인(S15P31C101-596). 간호사(NURSE)만 */
  private static final String ALERT_CONFIRM_PATH = "/api/alerts/*/confirm";

  /** 병동 전체·환자별 경보 목록. 간호사(NURSE)만 */
  private static final String ALERTS_PATH = "/api/alerts";

  /** 병동 미처리 목록(S15P31C101-593). 간호사(NURSE)만 */
  private static final String PENDING_PATH = "/api/wards/*/pending";

  /** 환자 미정 구술의 환자 선택(S15P31C101-593). 간호사(NURSE)만 */
  private static final String DICTATION_RESOLVE_PATH = "/api/dictations/*/resolve";

  /**
   * 병동 배치 등록(PUT)·관리자 설정값 변경(PATCH .../settings, S15P31C101-272). 수간호사(HEAD_NURSE)만
   *
   * <ul>
   *   <li>구역·침상 반경·야간 시간대가 바뀌면 위치 판정과 이탈·패턴 경보 기준이 바로 달라져 조회보다 좁게 연다
   *   <li>자기 병동만 바꿀 수 있는 것은 컨트롤러가 토큰의 병동과 비교해 403
   * </ul>
   */
  private static final String LAYOUT_PATH = "/api/wards/*/layout";

  private static final String LAYOUT_SETTINGS_PATH = "/api/wards/*/layout/settings";

  private static final String NURSE_ROLE = "NURSE";

  private static final String HEAD_NURSE_ROLE = "HEAD_NURSE";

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
  SecurityFilterChain permitAllFilterChain(
      HttpSecurity http, NurseAuthenticationConverter converter, ObjectMapper objectMapper)
      throws Exception {
    return withBearerToken(stateless(http), converter, objectMapper)
        .cors(Customizer.withDefaults())
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(HttpMethod.POST, SERVER_CAPTURE_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, SERVER_CAPTURE_JOB_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, CAPTURES_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, CAPTURE_DRAFT_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, ALERT_CONFIRM_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, VISIT_PATHS)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, ALERTS_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, PENDING_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.PUT, LAYOUT_PATH)
                    .hasRole(HEAD_NURSE_ROLE)
                    .requestMatchers(HttpMethod.PATCH, LAYOUT_SETTINGS_PATH)
                    .hasRole(HEAD_NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, DICTATION_RESOLVE_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, AUDIO_UPLOAD_PATHS)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, AUDIO_PLAYBACK_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(DRAFTS_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, MANUAL_NURSING_RECORD_PATH)
                    .hasRole(NURSE_ROLE)
                    .anyRequest()
                    .permitAll())
        .build();
  }

  @Bean
  @ConditionalOnProperty(
      name = "nightingale.security.permit-all",
      havingValue = "false",
      matchIfMissing = true)
  SecurityFilterChain authenticatedFilterChain(
      HttpSecurity http, NurseAuthenticationConverter converter, ObjectMapper objectMapper)
      throws Exception {
    return withBearerToken(stateless(http), converter, objectMapper)
        .cors(Customizer.withDefaults())
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(PUBLIC_PATHS)
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, LOGIN_PATH)
                    .permitAll()
                    // 브라우저 WebSocket 은 Authorization 헤더를 못 붙인다. 토큰은 핸드셰이크 인터셉터가 서브프로토콜에서 확인한다
                    .requestMatchers("/ws/**")
                    .permitAll()
                    .requestMatchers(HttpMethod.OPTIONS, "/**")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, SERVER_CAPTURE_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, SERVER_CAPTURE_JOB_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, CAPTURES_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, CAPTURE_DRAFT_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, ALERT_CONFIRM_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, VISIT_PATHS)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, ALERTS_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, PENDING_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.PUT, LAYOUT_PATH)
                    .hasRole(HEAD_NURSE_ROLE)
                    .requestMatchers(HttpMethod.PATCH, LAYOUT_SETTINGS_PATH)
                    .hasRole(HEAD_NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, DICTATION_RESOLVE_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, AUDIO_UPLOAD_PATHS)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.GET, AUDIO_PLAYBACK_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(DRAFTS_PATH)
                    .hasRole(NURSE_ROLE)
                    .requestMatchers(HttpMethod.POST, MANUAL_NURSING_RECORD_PATH)
                    .hasRole(NURSE_ROLE)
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

  /** 사용자 체인 전용. 로그인 토큰을 검증해 {@code NurseRef} 주체를 채운다. 서비스 키 체인에는 붙이지 않는다. */
  private static HttpSecurity withBearerToken(
      HttpSecurity http, NurseAuthenticationConverter converter, ObjectMapper objectMapper)
      throws Exception {
    AuthenticationEntryPoint entryPoint = unauthorizedEntryPoint(objectMapper);
    AccessDeniedHandler deniedHandler = forbiddenHandler(objectMapper);
    return http.oauth2ResourceServer(
            oauth ->
                oauth
                    .bearerTokenResolver(ignoringLogin())
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                    .authenticationEntryPoint(entryPoint)
                    .accessDeniedHandler(deniedHandler))
        .exceptionHandling(
            ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler));
  }

  /**
   * 로그인 요청에서는 Authorization 헤더를 읽지 않는다. 토큰 필터는 permitAll 보다 먼저 돌아서, 프런트가 만료된 토큰을 공통으로 붙여 보내면 다시
   * 로그인하려는 요청까지 401 로 막힌다.
   */
  private static BearerTokenResolver ignoringLogin() {
    RequestMatcher login =
        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN_PATH);
    DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
    return request -> login.matches(request) ? null : resolver.resolve(request);
  }

  /** 토큰이 없거나 틀리면 다른 오류와 같은 ProblemDetail + code 형식으로 401 을 준다. */
  private static AuthenticationEntryPoint unauthorizedEntryPoint(ObjectMapper objectMapper) {
    return (request, response, exception) ->
        writeProblem(request, response, ErrorCode.COMMON_UNAUTHORIZED, objectMapper);
  }

  /** 로그인은 했지만 역할이 맞지 않으면 같은 형식으로 403 을 준다. 리소스 서버 기본 처리기는 본문 없이 403 만 준다. */
  private static AccessDeniedHandler forbiddenHandler(ObjectMapper objectMapper) {
    return (request, response, exception) ->
        writeProblem(request, response, ErrorCode.COMMON_FORBIDDEN, objectMapper);
  }

  private static void writeProblem(
      HttpServletRequest request,
      HttpServletResponse response,
      ErrorCode error,
      ObjectMapper objectMapper)
      throws IOException {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "about:blank");
    body.put("title", error.getStatus().getReasonPhrase());
    body.put("status", error.getStatus().value());
    body.put("detail", error.getMessage());
    body.put("instance", request.getRequestURI());
    body.put("code", error.getCode());
    response.setStatus(error.getStatus().value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.getWriter().write(objectMapper.writeValueAsString(body));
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

  /** Spring Boot 가 기본 사용자와 임시 비밀번호를 만들어 로그에 찍는 것을 막는다. 계정은 EMR 이 확인한다. */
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
