package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 경보 → 웹 {@code SafetyEvent}: 패턴 변화 경보는 kind {@code pattern_change}, 근거 문구는 payload 의 summary. 낙상
 * 경보의 근거 문구는 지금처럼 비어 있다. Docker 불필요.
 */
class SafetyEventPayloadTest {

  @Test
  void behaviorAlertIsAPatternChangeWithTheSummaryAsEvidence() {
    SafetyEventPayload payload =
        SafetyEventPayload.from(
            alert(AlertType.BEHAVIOR, Map.of("summary", "보행 속도 0.92 → 0.71 m/s, 3일째")));

    assertThat(payload.kind()).isEqualTo("pattern_change");
    assertThat(payload.evidence()).isEqualTo("보행 속도 0.92 → 0.71 m/s, 3일째");
    assertThat(payload.status()).isEqualTo("open");
  }

  @Test
  void behaviorAlertWithoutSummaryHasNoEvidence() {
    assertThat(SafetyEventPayload.from(alert(AlertType.BEHAVIOR, Map.of("days", 3))).evidence())
        .isNull();
  }

  @Test
  void fallAlertsKeepEmptyEvidenceEvenWithASummaryKey() {
    SafetyEventPayload payload =
        SafetyEventPayload.from(alert(AlertType.FALL_SUSPECT, Map.of("summary", "무시됨")));

    assertThat(payload.kind()).isEqualTo("fall_suspected");
    assertThat(payload.evidence()).isNull();
  }

  @Test
  void everyAlertTypeHasAWebKind() {
    assertThat(SafetyEventPayload.kindOf(AlertType.FALL)).isEqualTo("fall");
    assertThat(SafetyEventPayload.kindOf(AlertType.FALL_SUSPECT)).isEqualTo("fall_suspected");
    assertThat(SafetyEventPayload.kindOf(AlertType.BEHAVIOR)).isEqualTo("pattern_change");
  }

  private static Alert alert(AlertType type, Map<String, Object> payload) {
    return Alert.open(
        new AlertCreateCommand(
            "evt-" + type,
            type,
            Source.AUTO,
            null,
            "P-0003",
            "ward-3",
            "305호",
            2,
            true,
            null,
            Instant.parse("2026-11-10T02:00:05Z"),
            payload),
        null);
  }
}
