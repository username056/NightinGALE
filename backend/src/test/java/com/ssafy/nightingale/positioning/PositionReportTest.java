package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 위치 팀 메시지 한 건의 JSON 읽기와 모양 검사. 서버가 쓰는 Jackson 3 설정과 같은 기본 매퍼로 읽는다. Docker 불필요. */
class PositionReportTest {

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void readsTheTeamSampleAndIgnoresFieldsTheServerDoesNotUse() {
    PositionReport report =
        mapper.readValue(
            """
            {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 3.12, "y_m": 1.80,
             "zone_id": "corridor", "measured_at_ms": 1730000000123, "age_ms": 150, "state": "valid",
             "anchor_ids": ["A","B","C"], "max_measurement_skew_ms": 40, "method": "least_squares_2d",
             "residual_m": 0.08, "config_version": "sim-layout-01", "ward_id": "ward-9"}
            """,
            PositionReport.class);

    assertThat(report.targetId()).isEqualTo("patient-tag-01");
    assertThat(report.targetKind()).isEqualTo(TargetKind.PATIENT_TAG);
    assertThat(report.xM()).isEqualTo(3.12);
    assertThat(report.yM()).isEqualTo(1.80);
    assertThat(report.zoneId()).isEqualTo("corridor");
    assertThat(report.state()).isEqualTo(PositionState.VALID);
    assertThat(report.measuredAt()).isEqualTo(Instant.ofEpochMilli(1730000000123L));
    assertThat(report.isWellFormed()).isTrue();
  }

  @Test
  void unknownWithNullsIsWellFormedAndMissingFieldsAreNot() {
    PositionReport unknown =
        mapper.readValue(
            """
            {"target_id": "patient-tag-02", "target_kind": "patient_tag", "x_m": null, "y_m": null,
             "zone_id": null, "state": "unknown", "measured_at_ms": 1730000000123}
            """,
            PositionReport.class);
    assertThat(unknown.isWellFormed()).isTrue();

    PositionReport noState =
        mapper.readValue(
            """
            {"target_id": "patient-tag-02", "target_kind": "patient_tag", "x_m": 1, "y_m": 2,
             "zone_id": "corridor", "measured_at_ms": 1730000000123}
            """,
            PositionReport.class);
    assertThat(noState.state()).isNull();
    assertThat(noState.isWellFormed()).as("state 가 없다").isFalse();

    PositionReport noTime =
        mapper.readValue(
            """
            {"target_id": "patient-tag-02", "target_kind": "patient_tag", "x_m": 1, "y_m": 2,
             "zone_id": "corridor", "state": "valid"}
            """,
            PositionReport.class);
    assertThat(noTime.isWellFormed()).as("measured_at_ms 가 없다").isFalse();

    PositionReport empty = mapper.readValue("{}", PositionReport.class);
    assertThat(empty.isWellFormed()).isFalse();
  }

  @ParameterizedTest(name = "state={0} x={1} y={2} zone={3} → {4}")
  @CsvSource({
    "valid, 1.0, 2.0, corridor, true",
    "valid, 1.0, 2.0, , true",
    "valid, 1.0, , corridor, false",
    "valid, , 2.0, corridor, false",
    "degraded, 1.0, 2.0, corridor, true",
    "stale, 1.0, 2.0, corridor, true",
    "stale, , , , false",
    "unknown, , , , true",
    "unknown, , , corridor, false",
    "unknown, 1.0, 2.0, , false",
  })
  void coordinatesMustMatchTheState(
      String state, Double x, Double y, String zone, boolean wellFormed) {
    PositionReport report =
        new PositionReport(
            "patient-tag-01",
            TargetKind.PATIENT_TAG,
            x,
            y,
            zone,
            PositionState.valueOf(state.toUpperCase()),
            1730000000123L);

    assertThat(report.isCoordinatesConsistentWithState()).isEqualTo(wellFormed);
    assertThat(report.isWellFormed()).isEqualTo(wellFormed);
  }

  @ParameterizedTest(name = "target_id=''{0}''")
  @CsvSource(value = {"''", "'   '"})
  void blankTargetIdIsNotWellFormed(String targetId) {
    PositionReport report =
        new PositionReport(
            targetId, TargetKind.PATIENT_TAG, 1.0, 1.0, "corridor", PositionState.VALID, 1L);
    assertThat(report.isWellFormed()).isFalse();
  }

  @Test
  void unknownEnumValuesAreRejectedAtParseTime() {
    assertThatThrownBy(
            () ->
                mapper.readValue(
                    """
                    {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1, "y_m": 2,
                     "zone_id": "corridor", "state": "VALID_ISH", "measured_at_ms": 1}
                    """,
                    PositionReport.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () ->
                mapper.readValue(
                    """
                    {"target_id": "patient-tag-01", "target_kind": "robot", "x_m": 1, "y_m": 2,
                     "zone_id": "corridor", "state": "valid", "measured_at_ms": 1}
                    """,
                    PositionReport.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () ->
                mapper.readValue(
                    """
                    {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": "three",
                     "y_m": 2, "zone_id": "corridor", "state": "valid", "measured_at_ms": 1}
                    """,
                    PositionReport.class))
        .as("좌표가 숫자가 아니다")
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void convertsToTheDashboardPayload() {
    PositionReport report =
        new PositionReport(
            "patient-tag-01",
            TargetKind.PATIENT_TAG,
            3.12,
            1.80,
            "corridor",
            PositionState.DEGRADED,
            1730000000123L);

    PositionUpdated live = report.toPositionUpdated("P-0003", false);
    assertThat(live.targetId()).isEqualTo("patient-tag-01");
    assertThat(live.emrPatientId()).isEqualTo("P-0003");
    assertThat(live.x()).isEqualTo(3.12);
    assertThat(live.state()).isEqualTo(PositionState.DEGRADED);
    assertThat(live.measuredAt()).isEqualTo(Instant.ofEpochMilli(1730000000123L));
    assertThat(live.replay()).isFalse();

    PositionUpdated replay = report.toPositionUpdated(null, true);
    assertThat(replay.emrPatientId()).isNull();
    assertThat(replay.replay()).isTrue();
  }
}
