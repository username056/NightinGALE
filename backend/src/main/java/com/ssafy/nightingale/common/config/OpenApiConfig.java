package com.ssafy.nightingale.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI({@code /swagger-ui.html}) 상단 정보. API 는 컨트롤러의 어노테이션에서 자동 수집된다. */
@Configuration
public class OpenApiConfig {

  @Bean
  OpenAPI nightingaleOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("NightinGALE API")
                .description(
                    "스마트 요양병원 시스템 관제·기록 서버. 앵커·앱 수집(ingest), 위치, 안전 이벤트, 차팅, 인계 API. "
                        + "실시간 위치·경보는 WebSocket /ws/wards/{wardId} 로 받는다.")
                .version("0.0.1"))
        // Swagger 의 Authorize 버튼에 로그인 토큰(accessToken)이나 서비스 키를 넣어 인증이 필요한 API 를 시험한다
        .components(
            new Components()
                .addSecuritySchemes(
                    "bearer",
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT"))
                .addSecuritySchemes(
                    "serviceKey",
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-Service-Key")
                        .description(
                            "/api/internal/** 용 서비스 키. local 재생 도구 키는 application-local.yaml 의 [REPLAY]")));
  }
}
