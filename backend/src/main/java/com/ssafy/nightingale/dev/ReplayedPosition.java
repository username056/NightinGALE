package com.ssafy.nightingale.dev;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * 재생 도구가 보내는 계산된 위치 한 건. 필드 이름은 UWB 개발 계획서 6.2 위치 출력(snake_case)을 따른다.
 *
 * <p>대시보드 {@code position.updated} 에 필요한 필드만 받는다. {@code age_ms}, {@code anchor_ids}, {@code
 * residual_m} 같은 나머지 필드는 보내도 무시한다.
 */
public record ReplayedPosition(
    @JsonProperty("target_id") @NotBlank String targetId,
    @JsonProperty("target_kind") @NotNull TargetKind targetKind,
    @JsonProperty("x_m") Double xM,
    @JsonProperty("y_m") Double yM,
    @JsonProperty("zone_id") String zoneId,
    @NotNull PositionState state,
    @JsonProperty("measured_at_ms") @NotNull Long measuredAtMs) {

  /** unknown 이면 x·y·zone 이 모두 null 이고, 그 외 상태면 x·y 가 둘 다 있어야 한다. */
  @JsonIgnore
  @AssertTrue(message = "state 가 unknown 이면 x_m·y_m·zone_id 가 모두 null, 그 외에는 x_m·y_m 이 있어야 합니다")
  public boolean isCoordinatesConsistentWithState() {
    if (state == null) {
      return true; // 누락은 @NotNull 이 따로 알린다
    }
    boolean bothPresent = xM != null && yM != null;
    boolean locationAbsent = xM == null && yM == null && zoneId == null;
    return state == PositionState.UNKNOWN ? locationAbsent : bothPresent;
  }

  /**
   * 대시보드로 보낼 payload 로 바꾼다. 재생 데이터라 replay 는 항상 true 다. 태그–환자 연결(patient)이 아직 없어 emrPatientId 는
   * null 로 보낸다.
   */
  PositionUpdated toPositionUpdated() {
    return new PositionUpdated(
        targetId,
        targetKind,
        null,
        xM,
        yM,
        zoneId,
        state,
        Instant.ofEpochMilli(measuredAtMs),
        true);
  }
}
