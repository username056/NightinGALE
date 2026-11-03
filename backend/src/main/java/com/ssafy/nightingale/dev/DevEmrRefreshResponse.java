package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.emr.dto.EmrRefreshResult;
import com.ssafy.nightingale.emr.dto.EmrRoster;
import java.time.Instant;
import java.util.List;

/**
 * API-11 응답.
 *
 * @param refreshedAt 다시 읽은 시각
 * @param changed 바뀐 환자가 한 명이라도 있었는지
 * @param emrStale 읽은 병동 중 EMR 이 응답하지 않아 마지막 명단을 그대로 둔 병동이 있는지
 * @param changedPatientIds 바뀐 환자 ID(병동 구분 없이 합침). 시연에서 누가 바뀌었는지 바로 보기 위한 값
 */
public record DevEmrRefreshResponse(
    Instant refreshedAt, boolean changed, boolean emrStale, List<String> changedPatientIds) {

  static DevEmrRefreshResponse of(Instant refreshedAt, List<EmrRefreshResult> results) {
    List<String> changed =
        results.stream().flatMap(r -> r.changedPatientIds().stream()).distinct().toList();
    boolean stale = results.stream().map(EmrRefreshResult::roster).anyMatch(EmrRoster::stale);
    return new DevEmrRefreshResponse(refreshedAt, !changed.isEmpty(), stale, changed);
  }
}
