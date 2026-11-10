package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.UUID;

/**
 * 현장 확인 결과(ALM-04)
 *
 * <ul>
 *   <li>같은 결과 재확인이면 처음 확인자·시각 그대로
 *   <li>closedAt: NOT_FALL 은 확인과 함께 종료돼 확인 시각과 같다. FALL 은 후처리 초안 확정 전까지 null
 * </ul>
 */
public record ConfirmedAlert(
    UUID alertId,
    AlertStatus status,
    ConfirmResult result,
    Instant confirmedAt,
    String confirmedBy,
    Instant closedAt) {

  static ConfirmedAlert from(Alert alert) {
    return new ConfirmedAlert(
        alert.getId(),
        alert.getStatus(),
        alert.getResult(),
        alert.getConfirmedAt(),
        alert.getConfirmedBy(),
        alert.getClosedAt());
  }
}
