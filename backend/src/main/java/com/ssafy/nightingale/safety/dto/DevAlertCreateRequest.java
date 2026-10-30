package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 개발용 경보 생성 입력. 필드는 {@link AlertCreateCommand} 와 같음, 출처는 항상 REPLAY
 *
 * @param eventId 비우면 새로 만듦. 같은 값으로 다시 보내면 중복 처리
 * @param occurredAt 비우면 지금
 */
public record DevAlertCreateRequest(
    String eventId,
    @NotNull AlertType type,
    String tagId,
    String emrPatientId,
    @NotBlank String wardCode,
    String roomName,
    Integer bedNo,
    Boolean fallHighRisk,
    String deviceSerial,
    Instant occurredAt,
    Map<String, Object> payload) {

  public AlertCreateCommand toCommand(Instant now) {
    return new AlertCreateCommand(
        eventId == null || eventId.isBlank() ? "dev-" + UUID.randomUUID() : eventId,
        type,
        Source.REPLAY,
        tagId,
        emrPatientId,
        wardCode,
        roomName,
        bedNo,
        fallHighRisk,
        deviceSerial,
        occurredAt == null ? now : occurredAt,
        payload);
  }
}
