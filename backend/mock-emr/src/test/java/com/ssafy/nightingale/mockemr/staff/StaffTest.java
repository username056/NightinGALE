package com.ssafy.nightingale.mockemr.staff;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.mockemr.staff.domain.Staff;
import com.ssafy.nightingale.mockemr.staff.domain.StaffRole;
import org.junit.jupiter.api.Test;

class StaffTest {

  private final Staff staff =
      new Staff("N-001", "nurse01", "demo1234", "간호사 A", StaffRole.NURSE, "ward-3");

  @Test
  void passwordMatchesOnlyExactValue() {
    assertThat(staff.passwordMatches("demo1234")).isTrue();
    assertThat(staff.passwordMatches("demo123")).isFalse();
    assertThat(staff.passwordMatches("demo12345")).isFalse();
    assertThat(staff.passwordMatches("")).isFalse();
  }

  @Test
  void nullPasswordIsWrongInsteadOfCrashing() {
    assertThat(staff.passwordMatches(null)).isFalse();
  }
}
