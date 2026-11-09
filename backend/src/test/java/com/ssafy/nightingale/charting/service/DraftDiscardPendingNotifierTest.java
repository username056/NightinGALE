package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.dto.PendingChangedMessage;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DraftDiscardPendingNotifierTest {

  private final EmrPatientService emrPatientService = mock(EmrPatientService.class);
  private final RealtimePublisher realtimePublisher = mock(RealtimePublisher.class);
  private final DraftDiscardPendingNotifier notifier =
      new DraftDiscardPendingNotifier(emrPatientService, realtimePublisher);

  @AfterEach
  void tearDown() {
    notifier.shutdown();
  }

  @Test
  void notifiesPatientAndCaptureWardsWithoutBlockingTheListener() throws Exception {
    CountDownLatch lookupStarted = new CountDownLatch(1);
    CountDownLatch releaseLookup = new CountDownLatch(1);
    CountDownLatch broadcasts = new CountDownLatch(2);
    EmrPatient patient = mock(EmrPatient.class);
    given(patient.status()).willReturn(EmrPatientStatus.ADMITTED);
    given(patient.wardId()).willReturn("ward-patient");
    given(emrPatientService.lookup("P-0001"))
        .willAnswer(
            invocation -> {
              lookupStarted.countDown();
              releaseLookup.await();
              return Optional.of(new EmrPatientLookup(patient, false, Instant.now()));
            });
    doAnswer(
            invocation -> {
              broadcasts.countDown();
              return null;
            })
        .when(realtimePublisher)
        .broadcast(
            anyString(),
            eq(ChartingMessageTypes.PENDING_CHANGED),
            any(PendingChangedMessage.class));

    assertTimeoutPreemptively(
        Duration.ofSeconds(1), () -> notifier.on(event("P-0001", "ward-capture")));

    assertThat(lookupStarted.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(broadcasts.getCount()).isEqualTo(2);
    releaseLookup.countDown();
    assertThat(broadcasts.await(1, TimeUnit.SECONDS)).isTrue();
    verify(realtimePublisher)
        .broadcast(
            "ward-patient", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());
    verify(realtimePublisher)
        .broadcast(
            "ward-capture", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());
  }

  @Test
  void notifiesTheSameWardOnlyOnce() throws Exception {
    CountDownLatch broadcast = new CountDownLatch(1);
    EmrPatient patient = mock(EmrPatient.class);
    given(patient.status()).willReturn(EmrPatientStatus.ADMITTED);
    given(patient.wardId()).willReturn("ward-3");
    given(emrPatientService.lookup("P-0001"))
        .willReturn(Optional.of(new EmrPatientLookup(patient, false, Instant.now())));
    doAnswer(
            invocation -> {
              broadcast.countDown();
              return null;
            })
        .when(realtimePublisher)
        .broadcast("ward-3", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());

    notifier.on(event("P-0001", "ward-3"));

    assertThat(broadcast.await(1, TimeUnit.SECONDS)).isTrue();
    verify(realtimePublisher, times(1))
        .broadcast("ward-3", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());
  }

  @Test
  void stillNotifiesCaptureWardWhenPatientLookupFails() throws Exception {
    CountDownLatch broadcast = new CountDownLatch(1);
    given(emrPatientService.lookup("P-0001")).willThrow(new IllegalStateException("EMR down"));
    doAnswer(
            invocation -> {
              broadcast.countDown();
              return null;
            })
        .when(realtimePublisher)
        .broadcast(
            "ward-capture", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());

    notifier.on(event("P-0001", "ward-capture"));

    assertThat(broadcast.await(1, TimeUnit.SECONDS)).isTrue();
    verify(realtimePublisher)
        .broadcast(
            "ward-capture", ChartingMessageTypes.PENDING_CHANGED, new PendingChangedMessage());
  }

  private static DraftDiscardedEvent event(String emrPatientId, String captureWardId) {
    return new DraftDiscardedEvent(
        UUID.randomUUID(), UUID.randomUUID(), emrPatientId, captureWardId, Instant.now());
  }
}
