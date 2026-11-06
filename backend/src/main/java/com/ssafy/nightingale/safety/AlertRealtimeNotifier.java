package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import com.ssafy.nightingale.ward.service.WardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 경보 생성·변경 실시간 메시지의 병동 조회와 실패 격리를 한 곳에서 담당한다. */
@Slf4j
@Component
@RequiredArgsConstructor
class AlertRealtimeNotifier {

  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;

  void publishCreated(String wardCode, Alert alert) {
    publish(wardCode, SafetyMessageTypes.SAFETY_EVENT_CREATED, alert);
  }

  void publishUpdated(Alert alert) {
    String wardCode;
    try {
      wardCode =
          alert.getWardId() == null ? null : wardService.codeOf(alert.getWardId()).orElse(null);
    } catch (RuntimeException e) {
      log.error("alert ward lookup failed, skipping realtime alertId={}", alert.getId(), e);
      return;
    }
    publish(wardCode, SafetyMessageTypes.SAFETY_EVENT_UPDATED, alert);
  }

  private void publish(String wardCode, String type, Alert alert) {
    if (wardCode == null || wardCode.isBlank()) {
      log.warn("alert has no ward code, skipping realtime alertId={} type={}", alert.getId(), type);
      return;
    }
    try {
      realtimePublisher.broadcast(wardCode, type, SafetyEventPayload.from(alert));
    } catch (RuntimeException e) {
      log.error(
          "alert realtime publish failed alertId={} ward={} type={}",
          alert.getId(),
          wardCode,
          type,
          e);
    }
  }
}
