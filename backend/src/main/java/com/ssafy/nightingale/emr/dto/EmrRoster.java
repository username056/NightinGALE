package com.ssafy.nightingale.emr.dto;

import com.ssafy.nightingale.emr.client.EmrPatient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 메모리에 둔 병동 환자 명단과 그 상태. 환자 정보가 들어가는 응답은 {@code stale}·{@code fetchedAt} 을 {@code emrStale}·{@code
 * emrFetchedAt} 으로 붙인다(노션 API 명세서 공통 규칙 'EMR 장애 표시').
 *
 * @param patients 입원 중인 환자. EMR 이 준 순서(병실·침상)
 * @param fetchedAt 이 명단을 EMR 에서 마지막으로 성공해서 읽은 시각
 * @param stale 그 뒤 다시 읽기에 실패해 오래된 명단을 쓰는 중이면 true
 */
public record EmrRoster(
    String wardId, List<EmrPatient> patients, Instant fetchedAt, boolean stale) {

  public EmrRoster {
    patients = List.copyOf(patients);
  }

  /** 환자 한 명을 넣는다. 같은 ID 가 있으면 바꾸고 없으면 뒤에 붙인다. 다음 refresh 가 EMR 순서로 다시 맞춘다 */
  public EmrRoster with(EmrPatient patient) {
    List<EmrPatient> updated = new ArrayList<>(patients);
    updated.removeIf(p -> p.emrPatientId().equals(patient.emrPatientId()));
    updated.add(patient);
    return new EmrRoster(wardId, updated, fetchedAt, stale);
  }

  public EmrRoster markStale() {
    return stale ? this : new EmrRoster(wardId, patients, fetchedAt, true);
  }
}
