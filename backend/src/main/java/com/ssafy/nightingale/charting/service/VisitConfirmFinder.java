package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.repository.VisitRepository;
import com.ssafy.nightingale.safety.ConfirmVisitFinder;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 경보 현장 확인 때 확인 간호사의 방문을 찾는다. 방문 기록이 차팅에 있어 차팅이 구현한다.
 *
 * <p>경보 발생은 태그 시계, 방문 종료는 폰 시계라 서로 어긋날 수 있다. 경보 직전에 끝난 방문을 잘못 빼지 않게 {@link #CLOCK_TOLERANCE} 만큼 앞까지
 * 본다.
 */
@Component
@RequiredArgsConstructor
class VisitConfirmFinder implements ConfirmVisitFinder {

  static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(2);

  private final VisitRepository visitRepository;

  @Override
  public Optional<UUID> find(
      String staffId, String emrPatientId, Instant alertOccurredAt, Instant confirmedAt) {
    return visitRepository
        .findOverlapping(staffId, emrPatientId, alertOccurredAt.minus(CLOCK_TOLERANCE), confirmedAt)
        .stream()
        .findFirst();
  }
}
