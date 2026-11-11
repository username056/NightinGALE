package com.ssafy.nightingale.mockemr.nursing.repository;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import java.util.List;
import java.util.function.Function;

/** 간호기록 저장소. 받은 기록은 다시 켜도 남고, 초기화하면 지워진다. */
public interface NursingRecordRepository {

  /**
   * externalId 가 처음이면 {@code create} 로 기록을 만들어 저장하고, 이미 있으면 처음 저장한 기록을 그대로 돌려준다.
   *
   * @param create 새 기록 ID 를 받아 기록을 만든다
   */
  Saved saveIfAbsent(String externalId, Function<String, NursingRecord> create);

  /** 환자의 기록. 간호 일시 최신순. */
  List<NursingRecord> findByPatient(String emrPatientId);

  /** 받은 기록을 모두 지운다(초기화). 기록 ID 번호는 처음으로 돌아가지 않고 이어진다(지운 기록의 ID 를 다시 주지 않는다). */
  void deleteAll();

  /**
   * @param created 이번에 새로 저장했으면 true, 이미 있던 기록이면 false
   */
  record Saved(NursingRecord record, boolean created) {}
}
