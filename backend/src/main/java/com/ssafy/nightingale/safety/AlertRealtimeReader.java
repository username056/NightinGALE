package com.ssafy.nightingale.safety;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** AFTER_COMMIT 리스너가 새 영속성 컨텍스트에서 확정된 경보를 짧게 읽는다. */
@Service
@RequiredArgsConstructor
class AlertRealtimeReader {

  private final AlertRepository alertRepository;

  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public Optional<Alert> find(UUID alertId) {
    return alertRepository.findById(alertId);
  }
}
