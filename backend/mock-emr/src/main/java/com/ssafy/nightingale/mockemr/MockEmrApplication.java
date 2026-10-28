package com.ssafy.nightingale.mockemr;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 시연용 가짜 EMR. 우리 서버(NightinGALE)가 HTTP 로만 부르는 '남의 시스템' 역할이다. DB 없이 시드 JSON 을 메모리에 올리고, 재시작하면 처음 상태로
 * 돌아간다.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MockEmrApplication {

  public static void main(String[] args) {
    SpringApplication.run(MockEmrApplication.class, args);
  }
}
