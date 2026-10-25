package com.ssafy.nightingale;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** 컨텍스트가 뜨고 Flyway 마이그레이션이 실제 PostgreSQL 에 적용되는지 확인한다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class NightingaleApplicationTests {

  @Test
  void contextLoads() {}
}
