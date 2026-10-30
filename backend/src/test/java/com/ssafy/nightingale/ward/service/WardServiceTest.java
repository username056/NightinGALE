package com.ssafy.nightingale.ward.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** 병동 코드 → ID 변환. 기본 병동은 V2 마이그레이션이 넣는다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class WardServiceTest {

  @Autowired private WardService wardService;

  @Test
  void knownCodeFromTheMigrationResolvesToAnId() {
    assertThat(wardService.idOf("ward-3")).isPresent();
    assertThat(wardService.idOf("ward-2")).isPresent();
    assertThat(wardService.idOf("ward-3")).isNotEqualTo(wardService.idOf("ward-2"));
  }

  @Test
  void unknownCodeIsEmptyInsteadOfAnError() {
    assertThat(wardService.idOf("ward-9")).isEmpty();
  }

  @Test
  void missingCodeIsEmpty() {
    assertThat(wardService.idOf(null)).isEmpty();
    assertThat(wardService.idOf(" ")).isEmpty();
  }
}
