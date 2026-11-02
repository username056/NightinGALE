package com.ssafy.nightingale.patient.service;

import com.ssafy.nightingale.patient.domain.PatientLink;
import com.ssafy.nightingale.patient.repository.PatientLinkRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 태그 → 환자. 태그를 바꿔 달거나 퇴원해도 과거 시각의 환자를 찾을 수 있게 연결 기간으로 찾는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PatientLinkService {

  private final PatientLinkRepository patientLinkRepository;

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
}
