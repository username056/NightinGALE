package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 최근접 환자 태그로 환자 1명 자동 매칭(#322)
 *
 * <ul>
 *   <li>기준: 가까운 순서로 받은 후보 중 첫 번째 환자 태그 하나만 사용
 *   <li>계약상 Android는 환자 태그만 전송
 *   <li>간호사 폰·앵커 등 등록된 비환자 장치가 섞이면 방어적으로 건너뜀(검토 화면 후보 목록과 같은 기준)
 *   <li>첫 환자 태그가 미등록·미연결이면 REVIEW_REQUIRED. 다음 후보 자동 선택 없음
 *   <li>연결 판정: Capture 시점(capturedAt)의 태그-환자 연결 이력 기준
 *   <li>대화 속 이름·병실·침상은 매칭에 미사용
 *   <li>트랜잭션 없음: 조회마다 짧은 읽기만 수행
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class PatientMatcher {

  static final String REASON_NO_CANDIDATE = "후보 태그 없음";
  static final String REASON_UNREGISTERED = "가장 가까운 태그가 등록되지 않음";
  static final String REASON_NOT_LINKED = "가장 가까운 환자 태그에 연결된 환자 없음";
  static final String REASON_MATCHED = "가장 가까운 환자 태그로 자동 매칭";

  private final CaptureCandidateTagRepository candidateTagRepository;
  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;

  public PatientMatch match(Capture capture) {
    for (CaptureCandidateTag candidate :
        candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId())) {
      Optional<Device> device = deviceService.findByCode(candidate.getTagId());
      if (device.isEmpty()) {
        return PatientMatch.reviewRequired(REASON_UNREGISTERED);
      }
      if (!device.get().isPatientTag()) {
        continue;
      }
      return patientLinkService
          .patientAt(device.get().getId(), capture.getCapturedAt())
          .map(patientId -> PatientMatch.matched(patientId, REASON_MATCHED))
          .orElseGet(() -> PatientMatch.reviewRequired(REASON_NOT_LINKED));
    }
    return PatientMatch.reviewRequired(REASON_NO_CANDIDATE);
  }
}
