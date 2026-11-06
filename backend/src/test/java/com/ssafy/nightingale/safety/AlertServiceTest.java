package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 경보 저장·중복 처리·생성 알림 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AlertServiceTest {

  private static final Instant OCCURRED_AT = Instant.parse("2026-11-03T05:12:30Z");

  @Autowired private AlertService alertService;
  @Autowired private AlertRepository alertRepository;
  @Autowired private WardService wardService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PlatformTransactionManager transactionManager;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;

  @Test
  void newAlertIsStoredOpenWithItsWardAndAnnounced() {
    Map<String, Object> payload = new HashMap<>();
    payload.put("score", 0.91);
    payload.put("radarPresence", null);

    CreatedAlert created = alertService.createAlert(command(newEventId(), "ward-3", payload));

    assertThat(created.duplicated()).isFalse();
    Alert alert = alertRepository.findById(created.alertId()).orElseThrow();
    assertThat(alert.getStatus()).isEqualTo(AlertStatus.OPEN);
    assertThat(alert.getWardId()).isEqualTo(wardService.idOf("ward-3").orElseThrow());
    assertThat(alert.getEmrPatientId()).isEqualTo("P-0007");
    assertThat(alert.getBedNo()).isEqualTo(2);
    assertThat(alert.getOccurredAt()).isEqualTo(OCCURRED_AT);
    assertThat(alert.getPayload())
        .containsEntry("score", 0.91)
        .containsEntry("radarPresence", null);
    assertThat(alert.getCreatedAt()).isNotNull();

    ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(realtimePublisher)
        .broadcast(eq("ward-3"), eq(SafetyMessageTypes.SAFETY_EVENT_CREATED), event.capture());
    assertThat(event.getValue())
        .isEqualTo(
            new SafetyEventPayload(
                created.alertId(),
                "fall",
                "open",
                null,
                "P-0007",
                OCCURRED_AT,
                null,
                "305호",
                2,
                null,
                null,
                null,
                null,
                null));
  }

  @Test
  void sameEventIdReturnsTheExistingAlertWithoutAnnouncingAgain() {
    String eventId = newEventId();

    CreatedAlert first = alertService.createAlert(command(eventId, "ward-3", Map.of()));
    CreatedAlert second = alertService.createAlert(command(eventId, "ward-3", Map.of()));

    assertThat(second).isEqualTo(new CreatedAlert(first.alertId(), true));
    assertThat(countByEventId(eventId)).isEqualTo(1);
    verify(realtimePublisher, times(1)).broadcast(anyString(), anyString(), any());
  }

  @Test
  void sameEventIdArrivingTogetherMakesOneAlert() throws Exception {
    String eventId = newEventId();
    int callers = 8;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    List<Future<CreatedAlert>> results = new ArrayList<>();
    try {
      for (int i = 0; i < callers; i++) {
        Callable<CreatedAlert> call =
            () -> {
              start.await();
              return alertService.createAlert(command(eventId, "ward-3", Map.of()));
            };
        results.add(pool.submit(call));
      }
      start.countDown();
      List<CreatedAlert> created = new ArrayList<>();
      for (Future<CreatedAlert> result : results) {
        created.add(result.get());
      }

      assertThat(created).extracting(CreatedAlert::alertId).containsOnly(created.get(0).alertId());
      assertThat(created).filteredOn(c -> !c.duplicated()).hasSize(1);
      assertThat(countByEventId(eventId)).isEqualTo(1);
      verify(realtimePublisher, times(1)).broadcast(anyString(), anyString(), any());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void unknownWardCodeIsStoredWithoutWardAndStillAnnounced() {
    CreatedAlert created = alertService.createAlert(command(newEventId(), "ward-9", Map.of()));

    assertThat(alertRepository.findById(created.alertId()).orElseThrow().getWardId()).isNull();
    verify(realtimePublisher)
        .broadcast(eq("ward-9"), eq(SafetyMessageTypes.SAFETY_EVENT_CREATED), any());
  }

  @Test
  void missingWardCodeIsStoredWithoutAnnouncing() {
    CreatedAlert created = alertService.createAlert(command(newEventId(), null, Map.of()));

    assertThat(alertRepository.findById(created.alertId())).isPresent();
    verify(realtimePublisher, never()).broadcast(anyString(), anyString(), any());
  }

  @Test
  void alertStaysWhenTheCallerRollsBack() {
    String eventId = newEventId();

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              alertService.createAlert(command(eventId, "ward-3", Map.of()));
              status.setRollbackOnly();
            });

    assertThat(countByEventId(eventId)).isEqualTo(1);
  }

  @Test
  void payloadOfAnOpenAlertIsReplacedWhole() {
    CreatedAlert created =
        alertService.createAlert(command(newEventId(), "ward-3", Map.of("score", 0.7, "count", 1)));
    Map<String, Object> merged = new HashMap<>();
    merged.put("score", 0.95);
    merged.put("count", 2);
    merged.put("radarPresence", null);

    alertService.updatePayload(created.alertId(), merged);

    assertThat(alertRepository.findById(created.alertId()).orElseThrow().getPayload())
        .containsOnlyKeys("score", "count", "radarPresence")
        .containsEntry("score", 0.95)
        .containsEntry("count", 2);
  }

  @Test
  void payloadOfAMissingAlertCannotBeReplaced() {
    assertThatThrownBy(() -> alertService.updatePayload(UUID.randomUUID(), Map.of()))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.ALERT_NOT_FOUND);
  }

  @Test
  void payloadOfAConfirmedAlertCannotBeReplaced() {
    CreatedAlert created = alertService.createAlert(command(newEventId(), "ward-3", Map.of()));
    jdbcTemplate.update("UPDATE alert SET status = 'CONFIRMED' WHERE id = ?", created.alertId());

    assertThatThrownBy(() -> alertService.updatePayload(created.alertId(), Map.of("count", 2)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.ALERT_NOT_OPEN);
  }

  private static AlertCreateCommand command(
      String eventId, String wardCode, Map<String, Object> payload) {
    return new AlertCreateCommand(
        eventId,
        AlertType.FALL,
        Source.AUTO,
        "patient-tag-01",
        "P-0007",
        wardCode,
        "305호",
        2,
        true,
        "radar-305",
        OCCURRED_AT,
        payload);
  }

  private static String newEventId() {
    return "test-" + UUID.randomUUID();
  }

  private int countByEventId(String eventId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM alert WHERE event_id = ?", Integer.class, eventId);
  }
}
