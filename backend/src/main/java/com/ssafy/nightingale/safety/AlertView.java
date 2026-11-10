package com.ssafy.nightingale.safety;

import java.util.UUID;

/** 다른 도메인이 경보 사전 규칙을 검사할 때 필요한 최소 읽기 모델. */
public record AlertView(
    UUID alertId, AlertStatus status, ConfirmResult result, String emrPatientId) {

  static AlertView from(Alert alert) {
    return new AlertView(
        alert.getId(), alert.getStatus(), alert.getResult(), alert.getEmrPatientId());
  }
}
