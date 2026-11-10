package com.ssafy.nightingale.pattern.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code pattern.detected} payload 가 노션 명세·웹과 같은 값으로 나가는지: item·level·quality 는 소문자, 날짜는
 * YYYY-MM-DD, 평소 값이 없으면 null. Docker 불필요.
 */
class PatternFindingJsonTest {

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void valuesAreTheWebsLowercaseStringsAndDatesAreIso() {
    String json =
        mapper.writeValueAsString(
            new PatternFinding(
                "P-0003",
                "f-1",
                PatternItem.ACTIVITY_RANGE,
                PatternLevel.RECOVERED,
                null,
                3.0,
                "m",
                LocalDate.of(2026, 11, 8),
                3,
                PatternQuality.INSUFFICIENT,
                LocalDate.of(2026, 11, 10),
                "활동 반경 회복",
                true));

    assertThat(json)
        .contains("\"item\":\"activity_range\"")
        .contains("\"level\":\"recovered\"")
        .contains("\"quality\":\"insufficient\"")
        .contains("\"baseline\":null")
        .contains("\"startedOn\":\"2026-11-08\"")
        .contains("\"judgedFor\":\"2026-11-10\"")
        .contains("\"summary\":\"활동 반경 회복\"")
        .contains("\"replay\":true");
  }

  @Test
  void everyEnumValueIsLowercase() {
    assertThat(mapper.writeValueAsString(PatternItem.GAIT_SPEED)).isEqualTo("\"gait_speed\"");
    assertThat(mapper.writeValueAsString(PatternLevel.WATCH)).isEqualTo("\"watch\"");
    assertThat(mapper.writeValueAsString(PatternLevel.CHANGE)).isEqualTo("\"change\"");
    assertThat(mapper.writeValueAsString(PatternQuality.OK)).isEqualTo("\"ok\"");
  }
}
