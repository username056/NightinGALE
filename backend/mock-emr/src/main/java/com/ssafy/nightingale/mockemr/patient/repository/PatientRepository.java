package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import java.util.List;
import java.util.Optional;

/** 환자 저장소. 지금은 메모리 구현 하나뿐이고, 남겨야 할 일이 생기면 구현만 바꾼다. */
public interface PatientRepository {

  /** 병동의 입원 환자. 병실·침상 순. */
  List<Patient> findAdmittedByWard(String wardId);

  Optional<Patient> findById(String emrPatientId);
}
