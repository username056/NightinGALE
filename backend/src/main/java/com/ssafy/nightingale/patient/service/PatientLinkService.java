package com.ssafy.nightingale.patient.service;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.domain.PatientLink;
import com.ssafy.nightingale.patient.dto.PatientChangedPayload;
import com.ssafy.nightingale.patient.dto.PatientLinkResponse;
import com.ssafy.nightingale.patient.repository.PatientLinkRepository;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 환자–태그 연결·해제와 태그 → 환자 찾기. 태그를 바꿔 달거나 퇴원해도 과거 시각의 환자를 찾을 수 있게 연결 기간으로 남긴다.
 *
 * <p>연결이 바뀌면 커밋 뒤 태그 병동으로 {@code patient.changed} 를 보낸다. 받은 화면은 환자 목록(태그 ID 포함)을 다시 부른다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PatientLinkService {

  static final String REASON_LINKED = "TAG_LINKED";
  static final String REASON_UNLINKED = "TAG_UNLINKED";

  private final PatientLinkRepository patientLinkRepository;
  private final DeviceService deviceService;
  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;

  /**
   * 태그에 환자를 연결한다. 이미 같은 환자에 연결돼 있으면 그 연결을 그대로 돌려준다.
   *
   * <p>다른 환자에 연결된 태그는 거절한다. 잘못 단 태그로 다른 환자 이름의 경보가 나지 않게 먼저 해제하게 한다. EMR 에 있는 환자인지는 EMR 환자 조회가 생기면
   * 확인한다.
   *
   * @throws BusinessException 없는 장치면 DEVICE_NOT_FOUND, 환자 태그가 아니면 PATIENT_LINK_NOT_PATIENT_TAG, 다른
   *     환자에 연결돼 있으면 PATIENT_LINK_TAG_IN_USE
   */
  @Transactional
  public PatientLinkResponse link(String tagCode, String emrPatientId) {
    Device tag = deviceService.get(tagCode);
    if (!tag.isPatientTag()) {
      throw new BusinessException(ErrorCode.PATIENT_LINK_NOT_PATIENT_TAG);
    }
    Optional<PatientLink> active =
        patientLinkRepository.findByDeviceIdAndUnlinkedAtIsNull(tag.getId());
    if (active.isPresent()) {
      if (active.get().getEmrPatientId().equals(emrPatientId)) {
        return PatientLinkResponse.of(active.get(), tagCode);
      }
      throw new BusinessException(ErrorCode.PATIENT_LINK_TAG_IN_USE);
    }
    PatientLink link;
    try {
      link =
          patientLinkRepository.saveAndFlush(
              PatientLink.link(emrPatientId, tag.getId(), Instant.now()));
    } catch (DataIntegrityViolationException e) {
      // 같은 태그를 동시에 연결해 다른 쪽이 먼저 넣었다
      throw new BusinessException(ErrorCode.PATIENT_LINK_TAG_IN_USE);
    }
    publishAfterCommit(tag, emrPatientId, REASON_LINKED);
    return PatientLinkResponse.of(link, tagCode);
  }

  /**
   * 태그의 지금 연결을 끝낸다. 이력은 남기고 {@code unlinkedAt} 만 적는다.
   *
   * @return 끝낸 연결. 연결이 없었으면 빈 값
   * @throws BusinessException 없는 장치면 DEVICE_NOT_FOUND
   */
  @Transactional
  public Optional<PatientLinkResponse> unlink(String tagCode) {
    Device tag = deviceService.get(tagCode);
    return patientLinkRepository
        .findByDeviceIdAndUnlinkedAtIsNull(tag.getId())
        .map(
            link -> {
              link.unlink(Instant.now());
              publishAfterCommit(tag, link.getEmrPatientId(), REASON_UNLINKED);
              return PatientLinkResponse.of(link, tagCode);
            });
  }

  /**
   * 지금 그 태그를 단 환자. 위치·환자 카드(API-06·07)와 경보가 태그 ID 로 환자를 찾을 때 쓴다.
   *
   * @return EMR 환자 ID. 모르는 태그거나 연결이 없으면 빈 값(환자 미확인)
   */
  public Optional<String> resolveTag(String tagCode) {
    return deviceService
        .findByCode(tagCode)
        .flatMap(tag -> patientLinkRepository.findByDeviceIdAndUnlinkedAtIsNull(tag.getId()))
        .map(PatientLink::getEmrPatientId);
  }

  /**
   * 그 환자가 지금 단 태그 ID. 여러 개면 가장 최근에 연결한 것.
   *
   * @return 연결된 태그가 없으면 빈 값
   */
  public Optional<String> tagOf(String emrPatientId) {
    return patientLinkRepository
        .findFirstByEmrPatientIdAndUnlinkedAtIsNullOrderByLinkedAtDesc(emrPatientId)
        .flatMap(link -> deviceService.findById(link.getDeviceId()))
        .map(Device::getCode);
  }

  /** 여러 장치의 지금 환자(장치 내부 ID → EMR 환자 ID). 연결이 없는 장치는 빠진다 */
  public Map<UUID, String> currentPatients(Collection<UUID> deviceIds) {
    if (deviceIds.isEmpty()) {
      return Map.of();
    }
    return patientLinkRepository.findByDeviceIdInAndUnlinkedAtIsNull(deviceIds).stream()
        .collect(Collectors.toMap(PatientLink::getDeviceId, PatientLink::getEmrPatientId));
  }

  /**
   * {@code at} 시각에 그 태그를 달고 있던 환자.
   *
   * @return EMR 환자 ID. 연결이 없으면 빈 값(환자 미확인으로 처리)
   */
  public Optional<String> patientAt(UUID deviceId, Instant at) {
    return patientLinkRepository.findLinkedAt(deviceId, at).stream()
        .findFirst()
        .map(PatientLink::getEmrPatientId);
  }

  /** 커밋 전에 보내면 받은 화면이 다시 불러도 바뀌기 전 목록을 볼 수 있어 커밋 뒤에 보낸다. 실패해도 연결은 이미 저장됐으므로 로그만 남긴다 */
  private void publishAfterCommit(Device tag, String emrPatientId, String reason) {
    String wardCode = wardService.codeOf(tag.getWardId()).orElse(null);
    if (wardCode == null) {
      return;
    }
    PatientChangedPayload payload = new PatientChangedPayload(List.of(emrPatientId), reason);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              realtimePublisher.broadcast(wardCode, MessageTypes.PATIENT_CHANGED, payload);
            } catch (RuntimeException e) {
              log.error("patient link publish failed tag={} ward={}", tag.getCode(), wardCode, e);
            }
          }
        });
  }
}
