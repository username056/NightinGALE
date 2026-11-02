package com.ssafy.nightingale.device.dto;

import com.ssafy.nightingale.device.domain.Device;
import java.time.Instant;

/**
 * 장치 연결 상태. 실시간 {@code device.status} payload 이자 스냅샷(API-04)의 {@code devices} 항목이다. 웹 {@code
 * DeviceStatus} 타입과 같다.
 *
 * @param label 화면에 보일 이름. 따로 저장하지 않아 장치 ID 를 쓴다
 * @param battery 0~100. 모르면 null
 */
public record DeviceStatus(
    String deviceId,
    String kind,
    String label,
    boolean online,
    Integer battery,
    Instant lastSeenAt) {

  public static DeviceStatus of(Device device, Instant now) {
    return new DeviceStatus(
        device.getCode(),
        device.getKind(),
        device.getCode(),
        device.isOnlineAt(now),
        device.getBatteryPct(),
        device.getLastSeenAt());
  }
}
