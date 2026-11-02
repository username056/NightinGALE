package com.ssafy.nightingale.device.dto;

import com.ssafy.nightingale.device.domain.Device;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** 장치 한 대. 장치 목록(API-08) 항목에 연결 상태(DEV-03)를 더했다. */
public record DeviceResponse(
    @Schema(description = "장치 ID", example = "patient-tag-01") String deviceId,
    @Schema(description = "종류", example = "patient_tag") String kind,
    @Schema(description = "보드", example = "stella", nullable = true) String board,
    @Schema(description = "UWB 주소", example = "0021", nullable = true) String uwbAddress,
    @Schema(description = "병동 ID", example = "ward-3", nullable = true) String wardId,
    @Schema(description = "간호사 폰이면 EMR 직원 ID", example = "N-001", nullable = true) String staffId,
    @Schema(description = "환자 태그면 지금 연결된 EMR 환자 ID. 없으면 null", example = "P-0003", nullable = true)
        String emrPatientId,
    @Schema(description = "마지막 수신이 15초 안이면 true", example = "true") boolean online,
    @Schema(description = "배터리(%). 모르면 null", example = "80", nullable = true) Integer battery,
    @Schema(description = "마지막 수신 시각. 받은 적 없으면 null", nullable = true) Instant lastSeenAt) {

  public static DeviceResponse of(
      Device device, String wardCode, String emrPatientId, Instant now) {
    return new DeviceResponse(
        device.getCode(),
        device.getKind(),
        device.getBoard(),
        device.getUwbAddr(),
        wardCode,
        device.getStaffId(),
        emrPatientId,
        device.isOnlineAt(now),
        device.getBatteryPct(),
        device.getLastSeenAt());
  }
}
