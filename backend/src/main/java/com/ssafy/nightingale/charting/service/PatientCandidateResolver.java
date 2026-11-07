package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.PatientCandidateView;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 접수 후보 태그 → 환자 후보(이름·병실·침상). 초안 검토 조회와 미처리 목록(S15P31C101-593)이 같이 씀
 *
 * <ul>
 *   <li>미등록 태그·연결 없는 태그: 환자 없는 후보로 남김
 *   <li>간호사 폰·앵커 등 환자 태그가 아닌 장치: 제외
 *   <li>EMR 장애: 그 뒤 후보는 이름·병실 없이 환자 ID 만
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class PatientCandidateResolver {

  private final CaptureCandidateTagRepository candidateTagRepository;
  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;
  private final EmrPatientService emrPatientService;

  /** 접수 때 받은 후보 태그 순서대로 환자 후보. 태그-환자 연결은 접수 시각 기준, 같은 환자는 한 번 */
  public List<PatientCandidateView> resolve(Capture capture) {
    List<PatientCandidateView> result = new ArrayList<>();
    Set<String> seenPatients = new HashSet<>();
    boolean emrAvailable = true;
    for (CaptureCandidateTag candidate :
        candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId())) {
      Optional<Device> device = deviceService.findByCode(candidate.getTagId());
      if (device.isEmpty()) {
        result.add(unresolvedCandidate(candidate.getTagId()));
        continue;
      }
      if (!device.get().isPatientTag()) {
        // 간호사 폰·앵커 등 등록된 다른 장치: 환자 후보 아님 → 제외
        continue;
      }
      Optional<String> patientId =
          patientLinkService.patientAt(device.get().getId(), capture.getCapturedAt());
      if (patientId.isEmpty()) {
        result.add(unresolvedCandidate(candidate.getTagId()));
        continue;
      }
      if (!seenPatients.add(patientId.get())) {
        continue;
      }
      if (!emrAvailable) {
        result.add(candidateWithoutEmrDetails(candidate.getTagId(), patientId.get()));
        continue;
      }
      try {
        result.add(resolvedCandidate(candidate.getTagId(), patientId.get()));
      } catch (EmrUnavailableException ignored) {
        // EMR 장애 시 나머지 후보 조회 생략
        emrAvailable = false;
        result.add(candidateWithoutEmrDetails(candidate.getTagId(), patientId.get()));
      }
    }
    return result;
  }

  private PatientCandidateView resolvedCandidate(String tagId, String patientId) {
    Optional<EmrPatient> patient = emrPatientService.find(patientId);
    if (patient.isPresent()) {
      EmrPatient found = patient.get();
      return new PatientCandidateView(
          tagId, patientId, found.name(), found.roomName(), found.bedNo());
    }
    return candidateWithoutEmrDetails(tagId, patientId);
  }

  private static PatientCandidateView candidateWithoutEmrDetails(String tagId, String patientId) {
    return new PatientCandidateView(tagId, patientId, null, null, null);
  }

  private static PatientCandidateView unresolvedCandidate(String tagId) {
    return new PatientCandidateView(tagId, null, null, null, null);
  }
}
