package com.ssafy.nightingale;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 테스트용 PostgreSQL. compose.yaml 과 같은 메이저 버전을 쓴다. Docker 가 켜져 있어야 한다. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

  static final String POSTGRES_IMAGE = "postgres:18-alpine";

  @Bean
  @ServiceConnection
  public PostgreSQLContainer postgresContainer() {
    return new PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE));
  }
}
