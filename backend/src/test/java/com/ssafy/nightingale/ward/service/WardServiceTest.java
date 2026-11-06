package com.ssafy.nightingale.ward.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

/** 병동 코드 → ID 변환. 기본 병동은 V2 마이그레이션이 넣는다. */
class WardServiceTest extends AbstractIntegrationTest {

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
