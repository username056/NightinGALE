package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 경보 저장·생성 알림
 *
 * <p>{@link #createAlert}·{@link #confirm} 은 부르는 쪽 트랜잭션과 따로 커밋(REQUIRES_NEW)
 *
 * <ul>
 *   <li>같은 eventId 동시 유입으로 유일 제약 위반이 나도 부르는 쪽 트랜잭션은 실패로 안 바뀜
 *   <li>부르는 쪽이 나중에 롤백해도 경보는 남음
 * </ul>
 */
@Slf4j
@Service
public class AlertServiceImpl implements AlertService {

  /** 방문 기록 없이 확인한 뒤 이 시간 안에 같은 간호사의 방문이 잡히면 현장 확인 근거로 잇는다 */
  static final Duration CONFIRM_VISIT_GRACE = Duration.ofMinutes(2);

  private final AlertRepository alertRepository;
  private final WardService wardService;
  private final AlertRealtimeNotifier realtimeNotifier;
  private final ApplicationEventPublisher eventPublisher;
  private final ConfirmVisitFinder confirmVisitFinder;
  private final TransactionTemplate newTransaction;

  public AlertServiceImpl(
      AlertRepository alertRepository,
      WardService wardService,
      AlertRealtimeNotifier realtimeNotifier,
      ApplicationEventPublisher eventPublisher,
      ConfirmVisitFinder confirmVisitFinder,
      PlatformTransactionManager transactionManager) {
    this.alertRepository = alertRepository;
    this.wardService = wardService;
    this.realtimeNotifier = realtimeNotifier;
    this.eventPublisher = eventPublisher;
    this.confirmVisitFinder = confirmVisitFinder;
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
      realtimeNotifier.publishCreated(command.wardCode(), saved.alert());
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
  public ConfirmedAlert confirm(UUID alertId, ConfirmResult result, String staffId) {
    Confirmation confirmation =
        newTransaction.execute(status -> confirmInTransaction(alertId, result, staffId));
    // 트랜잭션을 이 메서드가 직접 열고 닫으므로 여기서부터는 커밋 후다
    if (confirmation.changed()) {
      realtimeNotifier.publishUpdated(confirmation.alert());
    }
    return ConfirmedAlert.from(confirmation.alert());
  }

  @Override
  public Optional<AlertView> find(UUID alertId) {
    return alertRepository.findById(alertId).map(AlertView::from);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void onVisitStarted(String emrPatientId, String staffId, UUID visitId) {
    // 도착 시각은 서버 시각. 폰(방문)·태그(발생) 시계가 서로 어긋나도 도착이 발생보다 앞서지 않게
    Instant now = Instant.now();
    Instant since = now.minus(CONFIRM_VISIT_GRACE);
    List<Alert> alerts =
        alertRepository.lockForVisit(emrPatientId, staffId, since, AlertStatus.CLOSED);
    for (Alert alert : alerts) {
      boolean arrived = alert.arrive(staffId, now);
      boolean linked = alert.linkConfirmVisit(staffId, visitId, since);
      if (arrived || linked) {
        eventPublisher.publishEvent(new AlertUpdatedEvent(alert.getId()));
      }
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<AlertView> lockForFollowup(UUID alertId) {
    return alertRepository.lockById(alertId).map(AlertView::from);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public CloseOutcome closeForFollowup(
      UUID alertId, String draftPatientId, String followupStaffId, Instant followupAt) {
    Instant now = Instant.now();
    int updated =
        alertRepository.closeForFollowup(
            alertId,
            draftPatientId,
            followupStaffId,
            followupAt,
            ConfirmResult.FALL,
            now,
            AlertType.FALL_TYPES,
            AlertStatus.OPEN,
            AlertStatus.CONFIRMED,
            AlertStatus.CLOSED);
    if (updated == 1) {
      linkFollowupVisit(alertId, followupStaffId, now);
      eventPublisher.publishEvent(new AlertClosedEvent(alertId));
      return CloseOutcome.CLOSED_NOW;
    }
    Alert alert = alertRepository.findById(alertId).orElse(null);
    if (alert == null) {
      return CloseOutcome.NOT_FOUND;
    }
    if (!AlertType.isFall(alert.getType())) {
      return CloseOutcome.NOT_FALL_TYPE;
    }
    if (alert.getEmrPatientId() != null && !alert.getEmrPatientId().equals(draftPatientId)) {
      return CloseOutcome.PATIENT_MISMATCH;
    }
    if (alert.getResult() == ConfirmResult.NOT_FALL) {
      return CloseOutcome.NOT_FALL;
    }
    if (alert.getStatus() == AlertStatus.CLOSED && alert.getResult() == ConfirmResult.FALL) {
      return CloseOutcome.ALREADY_CLOSED;
    }
    return CloseOutcome.NOT_CONFIRMED;
  }

  /**
   * 구술한 간호사가 이번 종료로 확인자가 됐고 현장 확인 근거가 비어 있으면, 그 간호사의 경보 뒤 방문을 잇는다. 현장에서 다른 간호사가 먼저 확인했으면 그 기록을 그대로
   * 둔다
   */
  private void linkFollowupVisit(UUID alertId, String followupStaffId, Instant now) {
    alertRepository
        .findById(alertId)
        .filter(closed -> closed.getConfirmVisitId() == null)
        .filter(closed -> followupStaffId.equals(closed.getConfirmedBy()))
        .flatMap(closed -> onSiteVisit(closed, followupStaffId, now))
        .ifPresent(visitId -> alertRepository.linkConfirmVisit(alertId, visitId));
  }

  /**
   * 조건부 갱신 후 다시 읽어 판정
   *
   * <ul>
   *   <li>먼저 경보 종류가 받는 결과인지 본다({@link AlertType#accepts}). 낙상 계열에 CHECKED, 위험 구역 접근에 FALL·NOT_FALL
   *       이면 상태와 상관없이 409 ALERT_RESULT_NOT_ALLOWED
   *   <li>1행: 이번 요청이 확인함. FALL 은 CONFIRMED, NOT_FALL·CHECKED 는 같은 UPDATE 로 CLOSED
   *   <li>0행 + 이미 같은 결과(CONFIRMED·CLOSED 무관): 재시도·동시 확인 → 처음 기록 반환
   *   <li>0행 + 그 외(다른 결과, 결과 없이 닫힌 경보): 409
   *   <li>확인 간호사가 경보 뒤 그 환자 곁에 있었던 방문을 함께 남김. 없으면 도착 기록 없이 확인(막지는 않음). 방문은 UPDATE 로 행을 잠근 뒤 찾는다. 같은
   *       환자 방문 시작({@link #onVisitStarted})이 이 행을 잠그고 있었다면 그 커밋을 기다린 뒤라 방문이 보인다
   *   <li>READ COMMITTED: 동시 갱신은 앞 트랜잭션 커밋까지 대기 후 WHERE 재평가 → 이어지는 조회도 커밋된 값
   * </ul>
   */
  private Confirmation confirmInTransaction(UUID alertId, ConfirmResult result, String staffId) {
    AlertType type =
        alertRepository
            .findById(alertId)
            .map(Alert::getType)
            .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    if (!AlertType.accepts(type, result)) {
      throw new BusinessException(ErrorCode.ALERT_RESULT_NOT_ALLOWED);
    }
    Instant now = Instant.now();
    boolean closesNow = result != ConfirmResult.FALL;
    int updated =
        alertRepository.confirmIfOpen(
            alertId,
            result,
            staffId,
            now,
            closesNow ? now : null,
            AlertStatus.OPEN,
            closesNow ? AlertStatus.CLOSED : AlertStatus.CONFIRMED);
    if (updated == 1) {
      alertRepository
          .findById(alertId)
          .flatMap(confirmed -> onSiteVisit(confirmed, staffId, now))
          .ifPresent(visitId -> alertRepository.linkConfirmVisit(alertId, visitId));
      if (result == ConfirmResult.NOT_FALL) {
        // 오경보: 이 경보에 붙은 낙상 후속 기록을 같은 트랜잭션에서 지운다(차팅이 받음). CHECKED 는 낙상이 아닌 경보라 후속 기록이 없다
        eventPublisher.publishEvent(new AlertDismissedEvent(alertId, staffId));
      }
    }
    Alert alert =
        alertRepository
            .findById(alertId)
            .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    if (updated == 1) {
      return new Confirmation(alert, true);
    }
    if (alert.getStatus() != AlertStatus.OPEN && alert.getResult() == result) {
      return new Confirmation(alert, false);
    }
    throw new BusinessException(ErrorCode.ALERT_NOT_OPEN);
  }

  /** 확인 간호사의 방문을 찾는다. 환자 미확인 경보는 찾을 기준이 없다 */
  private Optional<UUID> onSiteVisit(Alert alert, String staffId, Instant now) {
    if (alert.getEmrPatientId() == null) {
      return Optional.empty();
    }
    return confirmVisitFinder.find(staffId, alert.getEmrPatientId(), alert.getOccurredAt(), now);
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

  private record Saved(Alert alert, boolean created) {}

  private record Confirmation(Alert alert, boolean changed) {}
}
