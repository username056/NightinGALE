package com.ssafy.nightingale.mockemr.patient.service;

import com.ssafy.nightingale.mockemr.common.error.ErrorCode;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import com.ssafy.nightingale.mockemr.patient.dto.PatientResponse;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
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
        .orElseThrow(
            () ->
                new MockEmrException(
                    ErrorCode.PATIENT_NOT_FOUND, "환자를 찾을 수 없습니다: " + emrPatientId));
  }
}
