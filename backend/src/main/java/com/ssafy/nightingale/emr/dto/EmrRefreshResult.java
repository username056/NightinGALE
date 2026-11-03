package com.ssafy.nightingale.emr.dto;

import java.util.List;

/**
 * 병동 명단을 EMR 에서 다시 읽은 결과(EMR-03).
 *
 * @param roster 다시 읽은 명단. 실패했으면 stale 표시한 마지막 명단
 * @param changedPatientIds 옛 명단과 비교해 바뀐 환자 ID. 새로 입원, 퇴원·전동, 침상·낙상 고위험 등 값이 바뀐 환자. 처음 읽었거나 실패했으면 비어
 *     있다
 */
public record EmrRefreshResult(EmrRoster roster, List<String> changedPatientIds) {

  public EmrRefreshResult {
    changedPatientIds = List.copyOf(changedPatientIds);
  }

  public boolean changed() {
    return !changedPatientIds.isEmpty();
  }
}
