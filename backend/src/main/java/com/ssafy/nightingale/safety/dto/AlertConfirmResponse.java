package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.safety.AlertStatus;
import com.ssafy.nightingale.safety.ConfirmResult;
import com.ssafy.nightingale.safety.ConfirmedAlert;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 현장 확인 결과
 *
 * <ul>
 *   <li>같은 결과 재확인이면 처음 확인자·시각
 *   <li>낙상 후처리 기록은 여기서 안 만듦. 앱이 FALL_FOLLOWUP 구술 접수(alertId 포함)로 만듦
 * </ul>
 */
public record AlertConfirmResponse(
    @Schema(description = "경보 ID", example = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f") UUID alertId,
    @Schema(description = "바뀐 상태", example = "CONFIRMED") AlertStatus status,
    @Schema(description = "확인 결과", example = "FALL") ConfirmResult result,
    @Schema(description = "확인 시각", example = "2026-11-06T00:12:30Z") Instant confirmedAt,
    @Schema(description = "확인 간호사 EMR staffId", example = "N-0001") String confirmedBy) {

  public static AlertConfirmResponse from(ConfirmedAlert alert) {
    return new AlertConfirmResponse(
        alert.alertId(), alert.status(), alert.result(), alert.confirmedAt(), alert.confirmedBy());
  }
}
