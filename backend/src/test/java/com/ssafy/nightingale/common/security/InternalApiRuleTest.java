package com.ssafy.nightingale.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class InternalApiRuleTest {

  @Test
  void acceptsAPatternUnderTheInternalPrefix() {
    InternalApiRule rule = InternalApiRule.of("/api/internal/dev/**", "REPLAY");

    assertThat(rule.serviceIds()).containsExactly("REPLAY");
  }

  @Test
  void rejectsAPatternOutsideTheInternalPrefix() {
    assertThatThrownBy(() -> InternalApiRule.of("/api/events/**", "FALL_AI"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> InternalApiRule.of("/api/internal-archive/**", "FALL_AI"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsARuleWithoutServices() {
    assertThatThrownBy(() -> InternalApiRule.of("/api/internal/dev/**"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
