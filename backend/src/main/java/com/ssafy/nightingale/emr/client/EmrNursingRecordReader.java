package com.ssafy.nightingale.emr.client;

import java.util.List;
import java.util.Optional;

/**
 * EMR 간호기록 목록 읽기(MEMR-06). 저장({@link EmrNursingRecordClient})과 달리 실패를 결과로 나누지 않고, EMR 이 응답하지 않으면
 * {@link EmrUnavailableException}(503 {@code EMR_UNAVAILABLE})을 던진다.
 */
public interface EmrNursingRecordReader {

  /**
   * 환자의 간호기록. 간호 일시 최신순(EMR 이 준 순서).
   *
   * @return EMR 이 모르는 환자면 empty, 기록이 없으면 빈 목록
   */
  Optional<List<EmrSavedNursingRecord>> listByPatient(String emrPatientId);
}
