package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.safety.Alert;
import com.ssafy.nightingale.safety.AlertStatus;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.time.Instant;
import java.util.UUID;

/** 경보 목록용 DTO. 실시간 메시지 계약과 독립적으로 DB에 저장된 경보 이력을 보여 준다. */
public record AlertSummaryResponse(
    UUID alertId,
    AlertType type,
    AlertStatus status,
    ConfirmResult result,
    String emrPatientId,
    String tagId,
    String roomName,
    Integer bedNo,
    Boolean fallHighRisk,
    Source source,
    Instant occurredAt,
    Instant arrivedAt,
    String arrivedBy,
    Instant confirmedAt,
    String confirmedBy,
    Instant closedAt,
    Boolean confirmedOnSite) {

  public static AlertSummaryResponse from(Alert alert) {
    return new AlertSummaryResponse(
        alert.getId(),
        alert.getType(),
        alert.getStatus(),
        alert.getResult(),
        alert.getEmrPatientId(),
        alert.getTagId(),
        alert.getRoomName(),
        alert.getBedNo(),
        alert.getFallHighRisk(),
        alert.getSource(),
        alert.getOccurredAt(),
        alert.getArrivedAt(),
        alert.getArrivedBy(),
        alert.getConfirmedAt(),
        alert.getConfirmedBy(),
        alert.getClosedAt(),
        alert.confirmedOnSite());
  }
}
