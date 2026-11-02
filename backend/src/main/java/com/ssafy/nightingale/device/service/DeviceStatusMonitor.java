package com.ssafy.nightingale.device.service;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceStatus;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 장치 연결이 끊기거나 이어지면, 배터리가 바뀌면 병동 실시간 통로로 {@code device.status} 를 보낸다(웹 센서 연결 상태 패널).
 *
 * <p>수신은 데이터가 올 때 기록되지만({@link DeviceService#touch}) 끊김은 아무것도 오지 않는 것이라 주기적으로 확인한다. 서버가 뜬 뒤 첫 확인에서
 * 본 상태는 보내지 않는다. 그 상태는 스냅샷(API-04)으로 받는다. 그 뒤에 새로 등록된 장치는 처음 본 상태를 보낸다. 웹은 받은 장치를 목록에 더한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeviceStatusMonitor {

  private final DeviceService deviceService;
  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;

  /** 장치별 마지막으로 본 상태. {@link #check} 가 한 번에 하나씩만 고친다 */
  private final Map<UUID, DeviceStatus> lastSeen = new HashMap<>();

  /** 첫 확인을 마쳤는지 */
  private boolean initialized;

  @Scheduled(initialDelay = 5, fixedDelay = 5, timeUnit = TimeUnit.SECONDS)
  void checkNow() {
    check(Instant.now());
  }

  /**
   * {@code now} 기준으로 상태를 계산해 바뀐 장치만 보낸다. 병동이 없는 장치는 보낼 곳이 없어 건너뛴다.
   *
   * @return 보낸 메시지 수
   */
  synchronized int check(Instant now) {
    Map<UUID, String> wardCodes = wardService.codesById();
    int sent = 0;
    for (Device device : deviceService.findAll()) {
      String wardCode = wardCodes.get(device.getWardId());
      if (wardCode == null) {
        continue;
      }
      DeviceStatus status = DeviceStatus.of(device, now);
      DeviceStatus before = lastSeen.put(device.getId(), status);
      boolean send = before == null ? initialized : changed(before, status);
      if (!send) {
        continue;
      }
      try {
        realtimePublisher.broadcast(wardCode, MessageTypes.DEVICE_STATUS, status);
        sent++;
      } catch (RuntimeException e) {
        log.error("device status publish failed device={} ward={}", device.getCode(), wardCode, e);
      }
    }
    initialized = true;
    return sent;
  }

  /** 마지막 수신 시각만 바뀐 것은 보내지 않는다. 데이터가 오는 동안 몇 초마다 바뀌기 때문이다 */
  private static boolean changed(DeviceStatus before, DeviceStatus now) {
    return before.online() != now.online() || !Objects.equals(before.battery(), now.battery());
  }
}
