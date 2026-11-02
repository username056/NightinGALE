package com.ssafy.nightingale.mockemr.patient.service;

import com.ssafy.nightingale.mockemr.common.error.ErrorCode;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import com.ssafy.nightingale.mockemr.patient.dto.PatientResponse;
import com.ssafy.nightingale.mockemr.patient.dto.PatientUpdateRequest;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PatientService {

  private final PatientRepository patientRepository;

  public PatientService(PatientRepository patientRepository) {
    this.patientRepository = patientRepository;
  }

  /** 병동 입원 환자 명단. 퇴원 환자는 빠지고, 모르는 병동이면 빈 목록이다. */
  public List<PatientResponse> listAdmitted(String wardId) {
    return patientRepository.findAdmittedByWard(wardId).stream()
        .map(PatientResponse::from)
        .toList();
  }

  public PatientResponse get(String emrPatientId) {
    return patientRepository
        .findById(emrPatientId)
        .map(PatientResponse::from)
        .orElseThrow(() -> notFound(emrPatientId));
  }

  /** 보낸 값만 바꾼다(MEMR-04). 실제로 바뀐 값이 있을 때만 updatedAt 이 지금 시각이 된다. */
  public PatientResponse update(String emrPatientId, PatientUpdateRequest request) {
    if (request.isEmpty()) {
      throw new MockEmrException(ErrorCode.VALIDATION_FAILED, "바꿀 항목을 하나 이상 보내세요.");
    }
    String roomName = request.roomName() == null ? null : request.roomName().strip();
    Instant now = Instant.now();
    return patientRepository
        .update(
            emrPatientId,
            patient ->
                patient.withChanges(
                    roomName, request.bedNo(), request.fallHighRisk(), request.status(), now))
        .map(PatientResponse::from)
        .orElseThrow(() -> notFound(emrPatientId));
  }

  private static MockEmrException notFound(String emrPatientId) {
    return new MockEmrException(ErrorCode.PATIENT_NOT_FOUND, "환자를 찾을 수 없습니다: " + emrPatientId);
  }
}
