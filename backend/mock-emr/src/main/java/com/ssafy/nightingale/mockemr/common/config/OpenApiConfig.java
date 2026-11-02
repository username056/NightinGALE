package com.ssafy.nightingale.mockemr.common.config;

import com.ssafy.nightingale.mockemr.common.security.ApiKeyInterceptor;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI({@code /swagger-ui.html}) 상단 정보. API 는 컨트롤러의 어노테이션에서 자동 수집된다. 간호기록 저장의 키는 오른쪽 위
 * Authorize 에 넣는다.
 */
@Configuration
public class OpenApiConfig {

  /** 간호기록 저장(MEMR-05)에 붙이는 보안 요구 이름 */
  public static final String API_KEY_SCHEME = "X-API-KEY";

  @Bean
  OpenAPI mockEmrOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Mock EMR API")
                .description(
                    "시연용 가짜 EMR. 직원 계정 확인, 입원 환자 명단과 수정, 간호기록 받기를 한다. 고친 환자 정보와 받은 간호기록은 "
                        + "H2 에 저장하며, Docker(compose)로 띄우면 다시 켜도 남는다(bootRun·테스트는 메모리 DB). "
                        + "초기화(POST /admin/reset)하면 처음 상태로 돌아간다. 내부망 전용이라 간호기록 저장만 X-API-KEY 를 받는다.")
                .version("0.0.1"))
        .components(
            new Components()
                .addSecuritySchemes(
                    API_KEY_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name(ApiKeyInterceptor.HEADER)));
  }
}
