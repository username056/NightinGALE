package com.ssafy.nightingale.dev;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ReplayedPositionTest {

  private static final long MEASURED_AT_MS = 1730000000123L;

  @Test
  void unknownPositionMustNotContainCoordinatesOrZone() {
    assertThat(
            position(null, null, "room-101", PositionState.UNKNOWN)
                .isCoordinatesConsistentWithState())
        .isFalse();
    assertThat(position(null, null, null, PositionState.UNKNOWN).isCoordinatesConsistentWithState())
        .isTrue();
  }

  @Test
  void knownPositionMustContainBothCoordinates() {
    assertThat(
            position(3.12, null, "corridor", PositionState.VALID)
                .isCoordinatesConsistentWithState())
        .isFalse();
    assertThat(
            position(3.12, 1.80, "corridor", PositionState.VALID)
                .isCoordinatesConsistentWithState())
        .isTrue();
  }

  @Test
  void convertsToTheDashboardPayloadAsReplayData() {
    PositionUpdated payload =
        position(3.12, 1.80, "corridor", PositionState.VALID).toPositionUpdated();

    assertThat(payload.targetId()).isEqualTo("patient-tag-01");
    assertThat(payload.targetKind()).isEqualTo(TargetKind.PATIENT_TAG);
    assertThat(payload.emrPatientId()).isNull();
    assertThat(payload.measuredAt()).isEqualTo(Instant.ofEpochMilli(MEASURED_AT_MS));
    assertThat(payload.replay()).isTrue();
  }

  private static ReplayedPosition position(Double x, Double y, String zoneId, PositionState state) {
    return new ReplayedPosition(
        "patient-tag-01", TargetKind.PATIENT_TAG, x, y, zoneId, state, MEASURED_AT_MS);
  }
}
