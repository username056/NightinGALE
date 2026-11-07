package com.ssafy.nightingale.charting.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.dto.BindingNeededMessage;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 트랜잭션 안에서 불렸을 때 커밋 뒤로 미루는지(S15P31C101-593). 병동 규칙·실패 격리는 DraftGenerationIntegrationTest */
class DraftReadyNotifierTest {

  private final RealtimePublisher publisher = mock(RealtimePublisher.class);
  private final DraftReadyNotifier notifier =
      new DraftReadyNotifier(mock(EmrPatientService.class), publisher);
  private final UUID draftId = UUID.randomUUID();
  private Capture capture;

  @BeforeEach
  void setUp() {
    capture =
        Capture.record(
            "N-001",
            UUID.randomUUID(),
            UUID.randomUUID(),
            TemplateType.ROUNDING,
            Instant.parse("2026-11-07T01:00:00Z"),
            null,
            "ward-3");
    ReflectionTestUtils.setField(capture, "id", UUID.randomUUID());
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  @Test
  void insideATransactionTheNotificationWaitsForTheCommit() {
    notifier.draftSaved(capture, PatientMatch.reviewRequired("후보 없음"), draftId);

    verifyNoInteractions(publisher);
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    verify(publisher)
        .broadcast(
            "ward-3",
            ChartingMessageTypes.BINDING_NEEDED,
            new BindingNeededMessage(capture.getId(), draftId));
  }

  @Test
  void aRolledBackTransactionSendsNothing() {
    notifier.draftSaved(capture, PatientMatch.reviewRequired("후보 없음"), draftId);

    TransactionSynchronizationManager.getSynchronizations()
        .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
    verifyNoInteractions(publisher);
  }
}
