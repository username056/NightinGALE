package com.ssafy.nightingale;

import org.springframework.boot.SpringApplication;

/**
 * IDE 에서 Testcontainers 로 DB 를 띄워 서버를 실행할 때 쓴다(compose 없이). 평소에는 {@code ./gradlew bootRun} 이
 * compose.yaml 을 올리므로 이 클래스는 필요 없다.
 */
public class TestNightingaleApplication {

  public static void main(String[] args) {
    SpringApplication.from(NightingaleApplication::main)
        .with(TestcontainersConfiguration.class)
        .run(args);
  }
}
