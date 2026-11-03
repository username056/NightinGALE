package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import com.ssafy.nightingale.ward.service.WardService;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 경보 저장·생성 알림
 *
 * <p>{@link #createAlert} 는 부르는 쪽 트랜잭션과 따로 커밋(REQUIRES_NEW)
 *
 * <ul>
 *   <li>같은 eventId 동시 유입으로 유일 제약 위반이 나도 부르는 쪽 트랜잭션은 실패로 안 바뀜
 *   <li>부르는 쪽이 나중에 롤백해도 경보는 남음
 * </ul>
 */
@Slf4j
@Service
public class AlertServiceImpl implements AlertService {

  private final AlertRepository alertRepository;
  private final WardService wardService;
  private final RealtimePublisher realtimePublisher;
  private final TransactionTemplate newTransaction;

  public AlertServiceImpl(
      AlertRepository alertRepository,
      WardService wardService,
      RealtimePublisher realtimePublisher,
      PlatformTransactionManager transactionManager) {
    this.alertRepository = alertRepository;
    this.wardService = wardService;
    this.realtimePublisher = realtimePublisher;
    this.newTransaction = new TransactionTemplate(transactionManager);
    this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  public CreatedAlert createAlert(AlertCreateCommand command) {
    Saved saved;
    try {
      saved = newTransaction.execute(status -> saveIfAbsent(command));
    } catch (DataIntegrityViolationException e) {
      // 같은 eventId 동시 유입, 다른 쪽이 먼저 커밋 → 그 경보 반환
      Alert existing =
          newTransaction.execute(
              status -> alertRepository.findByEventId(command.eventId()).orElse(null));
      if (existing == null) {
        throw e;
      }
      return new CreatedAlert(existing.getId(), true);
    }
    if (saved.created()) {
      publishCreated(command.wardCode(), saved.alert());
    }
    return new CreatedAlert(saved.alert().getId(), !saved.created());
  }

  @Override
  @Transactional
  public void updatePayload(UUID alertId, Map<String, Object> payload) {
    Alert alert =
        alertRepository
            .findById(alertId)
            .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    alert.replacePayload(payload);
  }

  @Override
  public boolean exists(UUID alertId) {
    return alertRepository.existsById(alertId);
  }

  private Saved saveIfAbsent(AlertCreateCommand command) {
    return alertRepository
        .findByEventId(command.eventId())
        .map(existing -> new Saved(existing, false))
        .orElseGet(() -> new Saved(alertRepository.saveAndFlush(newAlert(command)), true));
  }

  private Alert newAlert(AlertCreateCommand command) {
    UUID wardId = wardService.idOf(command.wardCode()).orElse(null);
    if (wardId == null) {
      // 경보는 버리지 않음. 병동 없이 저장, 알림은 받은 코드로 송신
      log.warn(
          "alert ward not found, saving without ward eventId={} wardCode={}",
          command.eventId(),
          command.wardCode());
    }
    return Alert.open(command, wardId);
  }

  /** 커밋 후 호출. 알림 실패해도 경보는 이미 저장됐으므로 로그만 남김 */
  private void publishCreated(String wardCode, Alert alert) {
    if (wardCode == null || wardCode.isBlank()) {
      log.warn("alert has no ward code, skipping realtime alertId={}", alert.getId());
      return;
    }
    try {
      realtimePublisher.broadcast(
          wardCode, SafetyMessageTypes.SAFETY_EVENT_CREATED, SafetyEventPayload.from(alert));
    } catch (RuntimeException e) {
      log.error("alert realtime publish failed alertId={} ward={}", alert.getId(), wardCode, e);
    }
  }

  private record Saved(Alert alert, boolean created) {}
}
