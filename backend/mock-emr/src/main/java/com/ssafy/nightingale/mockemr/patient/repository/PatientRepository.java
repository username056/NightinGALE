package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** 환자 저장소. 지금은 메모리 구현 하나뿐이고, 남겨야 할 일이 생기면 구현만 바꾼다. */
public interface PatientRepository {

  /** 병동의 입원 환자. 병실·침상 순. */
  List<Patient> findAdmittedByWard(String wardId);

  Optional<Patient> findById(String emrPatientId);

  /**
   * 환자를 {@code change} 결과로 바꿔 넣는다. 같은 환자를 동시에 고쳐도 한쪽 변경이 사라지지 않게 한 번에 바꾼다.
   *
   * @return 바꾼 뒤의 환자. 없는 환자면 빈 값
   */
  Optional<Patient> update(String emrPatientId, UnaryOperator<Patient> change);
}
