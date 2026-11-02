package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** 환자 저장소. 고친 값은 다시 켜도 남고, 초기화하면 시드 값으로 돌아간다. */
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

  /** 시드를 다시 읽어 환자를 모두 그 값으로 되돌린다(초기화). 간호기록이 환자를 가리키므로 기록을 먼저 지운 뒤 부른다. */
  void resetToSeed();
}
