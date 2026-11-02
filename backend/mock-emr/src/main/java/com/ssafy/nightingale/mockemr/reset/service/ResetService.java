package com.ssafy.nightingale.mockemr.reset.service;

import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 처음 상태로 되돌린다. 받은 간호기록을 지우고 환자를 시드 값으로 되돌린다. Mock EMR 전용이라 명세에 없다. */
@Service
public class ResetService {

  private final NursingRecordRepository nursingRecordRepository;
  private final PatientRepository patientRepository;

  public ResetService(
      NursingRecordRepository nursingRecordRepository, PatientRepository patientRepository) {
    this.nursingRecordRepository = nursingRecordRepository;
    this.patientRepository = patientRepository;
  }

  // 기록이 환자를 가리키므로 기록부터 지운다. 중간에 실패하면 둘 다 되돌린다
  @Transactional
  public void reset() {
    nursingRecordRepository.deleteAll();
    patientRepository.resetToSeed();
  }
}
