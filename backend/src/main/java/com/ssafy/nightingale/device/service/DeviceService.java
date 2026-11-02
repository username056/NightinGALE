package com.ssafy.nightingale.device.service;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.repository.DeviceRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 장치 조회와 연결 상태(마지막 수신 시각·배터리) 갱신. 다른 도메인은 장치 코드(예: patient-tag-01)로 부른다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeviceService {

  /** 마지막 수신 시각을 다시 쓰기까지의 최소 간격. 대시보드 연결 상태 표시에는 이 정도 지연이면 충분하다 */
  static final Duration TOUCH_INTERVAL = Duration.ofSeconds(5);

  private final DeviceRepository deviceRepository;

  /** 모르는 코드, null, 빈 문자열이면 빈 값 */
  public Optional<Device> findByCode(String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    return deviceRepository.findByCode(code);
  }

  public Optional<Device> findById(UUID id) {
    return deviceRepository.findById(id);
  }

  /**
   * 장치에서 데이터를 받았다고 기록한다. 마지막 기록에서 {@link #TOUCH_INTERVAL} 이 지나지 않았으면 쓰지 않는다.
   *
   * @param batteryPct 장치가 보낸 배터리(%). 없으면 null, 기존 값 유지
   */
  @Transactional
  public void touch(UUID deviceId, Instant seenAt, Integer batteryPct) {
    deviceRepository.touch(deviceId, seenAt, batteryPct, seenAt.minus(TOUCH_INTERVAL));
  }
}
