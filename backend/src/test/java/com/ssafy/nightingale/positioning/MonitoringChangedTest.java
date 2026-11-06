package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code monitoring.changed} payload 가 웹 대시보드({@code frontend/src/api/types.ts} 의 {@code
 * MonitoringChange})와 같은 값으로 나가는지: status·reason 은 소문자, 감시 중이면 reason 은 null 로 그대로 나간다. Docker 불필요.
 */
class MonitoringChangedTest {

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void notMonitoringUsesTheWebsLowercaseValues() {
    String json =
        mapper.writeValueAsString(
            new MonitoringChanged(
                "P-0003",
                MonitoringStatus.NOT_MONITORING,
                MonitoringReason.POSITION_UNKNOWN,
                Instant.parse("2026-11-06T01:00:00Z")));

    assertThat(json)
        .contains("\"emrPatientId\":\"P-0003\"")
        .contains("\"status\":\"not_monitoring\"")
        .contains("\"reason\":\"position_unknown\"")
        .contains("\"since\":");
  }

  @Test
  void everyReasonIsLowercase() {
    assertThat(mapper.writeValueAsString(MonitoringReason.TAG_UNLINKED))
        .isEqualTo("\"tag_unlinked\"");
    assertThat(mapper.writeValueAsString(MonitoringReason.INSUFFICIENT_DATA))
        .isEqualTo("\"insufficient_data\"");
    assertThat(mapper.writeValueAsString(MonitoringStatus.MONITORING)).isEqualTo("\"monitoring\"");
  }

  @Test
  void monitoringKeepsReasonNull() {
    String json =
        mapper.writeValueAsString(
            new MonitoringChanged(
                "P-0003",
                MonitoringStatus.MONITORING,
                null,
                Instant.parse("2026-11-06T01:00:00Z")));

    assertThat(json).contains("\"status\":\"monitoring\"").contains("\"reason\":null");
  }
}
