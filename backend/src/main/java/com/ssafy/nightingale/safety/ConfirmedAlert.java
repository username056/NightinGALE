package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.UUID;

/**
 * 현장 확인 결과(ALM-04)
 *
 * <ul>
 *   <li>같은 결과 재확인이면 처음 확인자·시각 그대로
 * </ul>
 */
public record ConfirmedAlert(
    UUID alertId,
    AlertStatus status,
    ConfirmResult result,
    Instant confirmedAt,
    String confirmedBy) {

  static ConfirmedAlert from(Alert alert) {
    return new ConfirmedAlert(
        alert.getId(),
        alert.getStatus(),
        alert.getResult(),
        alert.getConfirmedAt(),
        alert.getConfirmedBy());
  }
}
