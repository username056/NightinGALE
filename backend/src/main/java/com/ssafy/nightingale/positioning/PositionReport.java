package com.ssafy.nightingale.positioning;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * 위치 팀 프로그램이 보내는 계산된 위치 한 건. 필드 이름은 UWB 개발 계획서 6.2 위치 출력(snake_case)을 따른다.
 *
 * <p>대시보드 {@code position.updated} 에 필요한 7개만 받는다. {@code age_ms}, {@code anchor_ids}, {@code
 * residual_m}, {@code config_version} 같은 나머지 필드는 보내도 무시한다. MQTT 로 온 메시지는 Bean Validation 을 거치지 않으므로
 * {@link #isWellFormed()} 로 같은 조건을 확인한다.
 *
 * @param targetId 대상 논리 ID. 장치 코드와 같다(예: {@code patient-tag-01})
 * @param targetKind 환자 태그 / 간호사 폰. 간호사 폰 위치는 받지 않는다
 * @param xM 병동 도면 좌표 x(m)
 * @param yM 병동 도면 좌표 y(m)
 * @param zoneId (x, y)가 들어 있는 구역. 웹이 도면의 구역 이름으로 보여 준다
 * @param state 위치를 믿어도 되는 정도
 * @param measuredAtMs 거리를 측정한 시각(UTC epoch ms). 같은 태그에서 이보다 오래된 메시지는 버린다
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PositionReport(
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

  /** 필수 필드가 다 있고 좌표가 상태와 맞는지. MQTT 수신처럼 검증기를 거치지 않는 입구가 버릴 메시지를 가려낼 때 쓴다 */
  @JsonIgnore
  public boolean isWellFormed() {
    return targetId != null
        && !targetId.isBlank()
        && targetKind != null
        && state != null
        && measuredAtMs != null
        && isCoordinatesConsistentWithState();
  }

  @JsonIgnore
  public Instant measuredAt() {
    return Instant.ofEpochMilli(measuredAtMs);
  }

  /**
   * 대시보드로 보낼 payload 로 바꾼다.
   *
   * @param emrPatientId 태그와 연결된 환자. 연결이 없으면 null
   * @param replay 재생 도구(API-09)가 넣은 위치면 true
   */
  public PositionUpdated toPositionUpdated(String emrPatientId, boolean replay) {
    return new PositionUpdated(
        targetId, targetKind, emrPatientId, xM, yM, zoneId, state, measuredAt(), replay);
  }
}
