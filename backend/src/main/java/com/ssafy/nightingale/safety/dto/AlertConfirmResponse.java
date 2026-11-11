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
 *   <li>NOT_FALL·CHECKED 는 확인과 함께 종료돼 status CLOSED, closedAt = confirmedAt
 *   <li>낙상 후처리 기록은 여기서 안 만듦. 앱이 FALL_FOLLOWUP 구술 접수(alertId 포함)로 만듦
 * </ul>
 */
public record AlertConfirmResponse(
    @Schema(description = "경보 ID", example = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f") UUID alertId,
    @Schema(description = "최종 상태. FALL은 CONFIRMED, NOT_FALL·CHECKED는 CLOSED", example = "CONFIRMED")
        AlertStatus status,
    @Schema(description = "확인 결과", example = "FALL") ConfirmResult result,
    @Schema(description = "확인 시각", example = "2026-11-06T00:12:30Z") Instant confirmedAt,
    @Schema(description = "확인 간호사 EMR staffId", example = "N-0001") String confirmedBy,
    @Schema(description = "종료 시각. NOT_FALL·CHECKED 는 확인 시각, FALL 은 후처리 확정 전 null") Instant closedAt,
    @Schema(description = "확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있었는지. false 면 도착 기록 없이 확인")
        Boolean confirmedOnSite) {

  public static AlertConfirmResponse from(ConfirmedAlert alert) {
    return new AlertConfirmResponse(
        alert.alertId(),
        alert.status(),
        alert.result(),
        alert.confirmedAt(),
        alert.confirmedBy(),
        alert.closedAt(),
        alert.confirmedOnSite());
  }
}
