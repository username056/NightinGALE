package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 현장 확인한 간호사가 경보 뒤 그 환자 곁에 있었는지 찾는다. 방문 기록은 차팅이 갖고 있어 차팅이 구현한다(경보 → 차팅 의존을 만들지 않게).
 *
 * <p>확인을 막지는 않는다. 찾지 못하면 "도착 기록 없이 확인"으로 남는다.
 */
public interface ConfirmVisitFinder {

  /**
   * @return 경보 발생 시각부터 확인 시각 사이에 그 환자 곁에 있었던 이 간호사의 방문 ID. 없으면 빈 값
   */
  Optional<UUID> find(
      String staffId, String emrPatientId, Instant alertOccurredAt, Instant confirmedAt);
}
