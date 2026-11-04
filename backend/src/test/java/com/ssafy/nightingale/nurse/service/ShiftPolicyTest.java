package com.ssafy.nightingale.nurse.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.Shift;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 근무조 경계(07:00·19:00, Asia/Seoul). 입력 시각은 UTC 라 한국 시각보다 9시간 이르다. */
class ShiftPolicyTest {

  private final ShiftPolicy policy =
      new ShiftPolicy(
          new NightingaleProperties(
              null,
              null,
              null,
              null,
              null,
              new NightingaleProperties.Nurse(
                  Map.of(),
                  new NightingaleProperties.Shift("07:00", "19:00", ZoneId.of("Asia/Seoul"))),
              null,
              null));

  @ParameterizedTest(name = "{0} UTC ({1}) → {2}")
  @CsvSource({
    "2026-11-12T21:59:59Z, 한국 06:59:59, NIGHT",
    "2026-11-12T22:00:00Z, 한국 07:00, DAY",
    "2026-11-13T09:59:59Z, 한국 18:59:59, DAY",
    "2026-11-13T10:00:00Z, 한국 19:00, NIGHT",
    "2026-11-12T15:00:00Z, 한국 자정, NIGHT"
  })
  void decidesShiftBySeoulTime(String utc, String seoul, Shift expected) {
    assertThat(policy.shiftAt(Instant.parse(utc))).isEqualTo(expected);
  }
}
