package com.ssafy.nightingale.mockemr.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI({@code /swagger-ui.html}) 상단 정보. API 는 컨트롤러의 어노테이션에서 자동 수집된다. */
@Configuration
public class OpenApiConfig {

  @Bean
  OpenAPI mockEmrOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Mock EMR API")
                .description(
                    "시연용 가짜 EMR. 직원 계정 확인과 입원 환자 명단을 준다. 데이터는 시드 JSON 을 메모리에 올린 것이라 "
                        + "재시작하면 처음 상태로 돌아간다. 내부망 전용이라 인증이 없다.")
                .version("0.0.1"));
  }
}
