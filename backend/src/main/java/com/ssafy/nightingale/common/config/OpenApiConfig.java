package com.ssafy.nightingale.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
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
                .version("0.0.1"));
  }
}
