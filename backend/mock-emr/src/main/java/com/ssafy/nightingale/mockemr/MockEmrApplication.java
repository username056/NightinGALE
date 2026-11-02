package com.ssafy.nightingale.mockemr;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 시연용 가짜 EMR. 우리 서버(NightinGALE)가 HTTP 로만 부르는 '남의 시스템' 역할이다. 환자와 받은 간호기록은 H2 에 둔다. Docker(/data
 * 볼륨)로 띄우면 다시 켜도 남고, bootRun·테스트는 메모리 DB 라 끄면 사라진다. 처음 상태로 돌리려면 POST /admin/reset 을 부른다.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MockEmrApplication {

  public static void main(String[] args) {
    SpringApplication.run(MockEmrApplication.class, args);
  }
}
