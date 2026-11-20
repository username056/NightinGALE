package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.UUID;

/** 다른 도메인이 경보 사전 규칙을 검사할 때 필요한 최소 읽기 모델. */
public record AlertView(
    UUID alertId,
    AlertType type,
    AlertStatus status,
    ConfirmResult result,
    String emrPatientId,
    String tagId,
    Instant occurredAt) {

  static AlertView from(Alert alert) {
    return new AlertView(
        alert.getId(),
        alert.getType(),
        alert.getStatus(),
        alert.getResult(),
        alert.getEmrPatientId(),
        alert.getTagId(),
        alert.getOccurredAt());
  }

  /** 낙상 후속 기록을 붙일 수 있는 유형인지. 이상행동·이탈 접근 경보에는 붙이지 않는다 */
  public boolean fallType() {
    return AlertType.isFall(type);
  }
}
