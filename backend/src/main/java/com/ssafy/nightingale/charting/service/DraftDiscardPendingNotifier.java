package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.dto.PendingChangedMessage;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import jakarta.annotation.PreDestroy;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 폐기 커밋 뒤 관련 병동에 미처리 목록 재조회를 알린다. AFTER_COMMIT 요청 스레드에서는 worker에 넘기고 바로 반환하며, 실패는 이미 끝난 폐기를 뒤집지
 * 않는다.
 */
@Slf4j
@Component
class DraftDiscardPendingNotifier {

  private final EmrPatientService emrPatientService;
  private final RealtimePublisher realtimePublisher;
  private final ExecutorService executor;

  DraftDiscardPendingNotifier(
      EmrPatientService emrPatientService, RealtimePublisher realtimePublisher) {
    this.emrPatientService = emrPatientService;
    this.realtimePublisher = realtimePublisher;
    this.executor =
        Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("draft-discard-notifier").factory());
  }

  @TransactionalEventListener
  public void on(DraftDiscardedEvent event) {
    try {
      executor.execute(() -> send(event));
    } catch (RejectedExecutionException e) {
      log.warn("discard pending realtime rejected draftId={}", event.draftId());
    }
  }

  private void send(DraftDiscardedEvent event) {
    Set<String> wards = new LinkedHashSet<>();
    patientWard(event.emrPatientId(), event.draftId()).ifPresent(wards::add);
    if (hasText(event.captureWardId())) {
      wards.add(event.captureWardId());
    }
    if (wards.isEmpty()) {
      log.warn("discard pending realtime skipped, no ward draftId={}", event.draftId());
      return;
    }
    for (String ward : wards) {
      try {
        realtimePublisher.broadcast(
            ward, ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());
      } catch (RuntimeException e) {
        log.error("discard pending realtime failed draftId={} ward={}", event.draftId(), ward, e);
      }
    }
  }

  private Optional<String> patientWard(String emrPatientId, UUID draftId) {
    if (!hasText(emrPatientId)) {
      return Optional.empty();
    }
    try {
      return emrPatientService
          .lookup(emrPatientId)
          .map(EmrPatientLookup::patient)
          .filter(patient -> patient.status() == EmrPatientStatus.ADMITTED)
          .map(EmrPatient::wardId)
          .filter(DraftDiscardPendingNotifier::hasText);
    } catch (RuntimeException e) {
      log.warn(
          "discard pending patient ward lookup failed, capture ward only draftId={} error={}",
          draftId,
          e.getClass().getName());
      return Optional.empty();
    }
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }
}
