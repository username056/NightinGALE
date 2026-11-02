package com.ssafy.nightingale.device.service;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.dto.DeviceStatus;
import com.ssafy.nightingale.device.repository.DeviceRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 장치 등록·조회와 연결 상태(마지막 수신 시각·배터리) 갱신. 다른 도메인은 장치 코드(예: patient-tag-01)로 부른다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeviceService {

  /** 마지막 수신 시각을 다시 쓰기까지의 최소 간격. 대시보드 연결 상태 표시에는 이 정도 지연이면 충분하다 */
  static final Duration TOUCH_INTERVAL = Duration.ofSeconds(5);

  private final DeviceRepository deviceRepository;
  private final WardService wardService;

  /**
   * 장치를 등록한다.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND, 같은 장치 ID 가 있으면 DEVICE_DUPLICATED
   */
  @Transactional
  public Device register(DeviceRegisterRequest request) {
    UUID wardId = request.wardId() == null ? null : wardIdOf(request.wardId());
    if (deviceRepository.existsByCode(request.deviceId())) {
      throw new BusinessException(ErrorCode.DEVICE_DUPLICATED);
    }
    Device device =
        Device.register(
            request.deviceId(),
            request.kind(),
            request.board(),
            request.uwbAddress(),
            wardId,
            request.staffId());
    try {
      return deviceRepository.saveAndFlush(device);
    } catch (DataIntegrityViolationException e) {
      // 같은 ID 를 동시에 등록해 다른 쪽이 먼저 넣었다
      throw new BusinessException(ErrorCode.DEVICE_DUPLICATED);
    }
  }

  /** 모르는 코드, null, 빈 문자열이면 빈 값 */
  public Optional<Device> findByCode(String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    return deviceRepository.findByCode(code);
  }

  /**
   * 장치 ID 로 찾는다.
   *
   * @throws BusinessException 없으면 DEVICE_NOT_FOUND
   */
  public Device get(String code) {
    return findByCode(code).orElseThrow(() -> new BusinessException(ErrorCode.DEVICE_NOT_FOUND));
  }

  public Optional<Device> findById(UUID id) {
    return deviceRepository.findById(id);
  }

  public List<Device> findAll() {
    return deviceRepository.findAll();
  }

  /**
   * 병동의 장치. 종류·장치 ID 순.
   *
   * @param kind 이 종류만. null 이면 전부
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND
   */
  public List<Device> listByWard(String wardCode, String kind) {
    return deviceRepository.findByWardIdOrderByKindAscCodeAsc(wardIdOf(wardCode)).stream()
        .filter(device -> kind == null || kind.equals(device.getKind()))
        .toList();
  }

  /**
   * 병동 장치의 연결 상태. 스냅샷(API-04)의 {@code devices} 에 쓴다.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND
   */
  public List<DeviceStatus> statuses(String wardCode, Instant now) {
    return listByWard(wardCode, null).stream().map(device -> DeviceStatus.of(device, now)).toList();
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

  private UUID wardIdOf(String wardCode) {
    return wardService
        .idOf(wardCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
  }
}
