package com.ssafy.nightingale.mockemr.reset.service;

import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository;
import com.ssafy.nightingale.mockemr.nursing.service.NursingRecordSeeder;
import com.ssafy.nightingale.mockemr.patient.repository.PatientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 처음 상태로 되돌린다. 받은 간호기록을 지우고 환자를 시드 값으로 되돌린 뒤 간호기록 시드를 다시 넣는다(시각은 지금 기준). Mock EMR 전용이라 명세에 없다. */
@Service
public class ResetService {

  private final NursingRecordRepository nursingRecordRepository;
  private final PatientRepository patientRepository;
  private final NursingRecordSeeder nursingRecordSeeder;

  public ResetService(
      NursingRecordRepository nursingRecordRepository,
      PatientRepository patientRepository,
      NursingRecordSeeder nursingRecordSeeder) {
    this.nursingRecordRepository = nursingRecordRepository;
    this.patientRepository = patientRepository;
    this.nursingRecordSeeder = nursingRecordSeeder;
  }

  // 기록이 환자를 가리키므로 기록부터 지우고, 환자를 되돌린 뒤 시드 기록을 넣는다. 중간에 실패하면 모두 되돌린다
  @Transactional
  public void reset() {
    nursingRecordRepository.deleteAll();
    patientRepository.resetToSeed();
    nursingRecordSeeder.seedMissing();
  }
}
