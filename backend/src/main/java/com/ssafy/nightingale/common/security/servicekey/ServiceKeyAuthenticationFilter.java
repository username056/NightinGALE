package com.ssafy.nightingale.common.security.servicekey;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * {@code X-Service-Key} 를 검증해 내부 서비스로 인증한다.
 *
 * <p>서비스 키 체인({@code /api/internal/**}) 안에서만 쓰므로 경로를 직접 보지 않는다. 어떤 요청이 이 필터를 지나는지는 체인의 {@code
 * securityMatcher} 가 정한다. 스프링 빈으로 등록하지 않는다. 빈이면 Spring Boot 가 서블릿 컨테이너에도 등록해 체인 밖에서 한 번 더 호출된다.
 */
public final class ServiceKeyAuthenticationFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(ServiceKeyAuthenticationFilter.class);

  private final ServiceAuthenticator authenticator;
  private final AuthenticationEntryPoint authenticationEntryPoint;
  private final SecurityContextHolderStrategy securityContextHolderStrategy =
      SecurityContextHolder.getContextHolderStrategy();

  public ServiceKeyAuthenticationFilter(
      ServiceAuthenticator authenticator, AuthenticationEntryPoint authenticationEntryPoint) {
    this.authenticator = authenticator;
    this.authenticationEntryPoint = authenticationEntryPoint;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Optional<ServicePrincipal> principal = authenticator.authenticate(request);

    if (principal.isEmpty()) {
      securityContextHolderStrategy.clearContext();
      authenticationEntryPoint.commence(
          request, response, new BadCredentialsException("Missing or invalid service key"));
      return;
    }

    SecurityContext context = securityContextHolderStrategy.createEmptyContext();
    context.setAuthentication(new ServiceKeyAuthenticationToken(principal.get()));
    securityContextHolderStrategy.setContext(context);
    log.debug(
        "Authenticated internal service: serviceId={}, path={}",
        principal.get().serviceId(),
        request.getRequestURI());
    filterChain.doFilter(request, response);
  }
}
