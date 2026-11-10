package com.ssafy.nightingale.pattern.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.pattern.dto.PatternAlertOutcome;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternQuality;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.CreatedAlert;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** change 판정을 BEHAVIOR 경보 입력으로: 이벤트 ID(실제·시연용), 출처, 발생 시점 환자 정보, payload, 결과값. Docker 불필요. */
class PatternAlertRaiserTest {

  private static final Instant RECEIVED = Instant.parse("2026-11-10T02:00:05Z");

  private final AlertService alertService = mock(AlertService.class);
  private final PatternAlertRaiser raiser = new PatternAlertRaiser(alertService);

  @Test
  void aRealChangeBecomesABehaviorAlertKeyedByPatientItemAndStartDay() {
    given(alertService.createAlert(any())).willReturn(new CreatedAlert(UUID.randomUUID(), false));

    assertThat(raiser.raise(finding(PatternLevel.CHANGE, false), patient(), RECEIVED))
        .isEqualTo(PatternAlertOutcome.CREATED);

    AlertCreateCommand command = captured();
    assertThat(command.eventId()).isEqualTo("behavior:P-0003:gait_speed:2026-11-08");
    assertThat(command.type()).isEqualTo(AlertType.BEHAVIOR);
    assertThat(command.source()).isEqualTo(Source.AUTO);
    assertThat(command.tagId()).as("판정은 환자 기준이라 태그 없음").isNull();
    assertThat(command.deviceSerial()).isNull();
    assertThat(command.emrPatientId()).isEqualTo("P-0003");
    assertThat(command.wardCode()).isEqualTo("ward-3");
    assertThat(command.roomName()).isEqualTo("305호");
    assertThat(command.bedNo()).isEqualTo(2);
    assertThat(command.fallHighRisk()).isTrue();
    assertThat(command.occurredAt()).as("판정 날짜가 아니라 받은 시각").isEqualTo(RECEIVED);
  }

  @Test
  void thePayloadCarriesTheFindingWithTheSummaryForTheBanner() {
    given(alertService.createAlert(any())).willReturn(new CreatedAlert(UUID.randomUUID(), false));

    raiser.raise(finding(PatternLevel.CHANGE, false), patient(), RECEIVED);

    assertThat(captured().payload())
        .containsEntry("findingId", "f-1")
        .containsEntry("item", "gait_speed")
        .containsEntry("level", "change")
        .containsEntry("baseline", 0.92)
        .containsEntry("current", 0.71)
        .containsEntry("unit", "m/s")
        .containsEntry("startedOn", "2026-11-08")
        .containsEntry("days", 3)
        .containsEntry("quality", "ok")
        .containsEntry("judgedFor", "2026-11-09")
        .containsEntry("summary", "보행 속도 0.92 → 0.71 m/s, 3일째");
  }

  /** 시연용은 판정 ID 로 구분해 리허설을 다시 해도 배너가 뜨고, 실제 판정을 막지 않는다 */
  @Test
  void aReplayedChangeIsKeyedByFindingIdAndMarkedAsReplay() {
    given(alertService.createAlert(any())).willReturn(new CreatedAlert(UUID.randomUUID(), false));

    raiser.raise(finding(PatternLevel.CHANGE, true), patient(), RECEIVED);

    AlertCreateCommand command = captured();
    assertThat(command.eventId()).isEqualTo("behavior-replay:f-1");
    assertThat(command.source()).isEqualTo(Source.REPLAY);
  }

  @Test
  void theSameChangeAgainIsReportedAsDuplicate() {
    given(alertService.createAlert(any())).willReturn(new CreatedAlert(UUID.randomUUID(), true));

    assertThat(raiser.raise(finding(PatternLevel.CHANGE, false), patient(), RECEIVED))
        .isEqualTo(PatternAlertOutcome.DUPLICATE);
  }

  @Test
  void watchAndRecoveredAreNotAlerts() {
    assertThat(raiser.raise(finding(PatternLevel.WATCH, false), patient(), RECEIVED))
        .isEqualTo(PatternAlertOutcome.NONE);
    assertThat(raiser.raise(finding(PatternLevel.RECOVERED, false), patient(), RECEIVED))
        .isEqualTo(PatternAlertOutcome.NONE);

    then(alertService).should(never()).createAlert(any());
  }

  /** 판정은 이미 메모리·카드 문구로 나갔으니 경보 실패로 판정 처리를 깨지 않는다 */
  @Test
  void aFailingAlertStoreIsReportedNotThrown() {
    given(alertService.createAlert(any())).willThrow(new IllegalStateException("db down"));

    assertThat(raiser.raise(finding(PatternLevel.CHANGE, false), patient(), RECEIVED))
        .isEqualTo(PatternAlertOutcome.FAILED);
  }

  private AlertCreateCommand captured() {
    ArgumentCaptor<AlertCreateCommand> captor = ArgumentCaptor.forClass(AlertCreateCommand.class);
    then(alertService).should().createAlert(captor.capture());
    return captor.getValue();
  }

  private static PatternFinding finding(PatternLevel level, boolean replay) {
    return new PatternFinding(
        "P-0003",
        "f-1",
        PatternItem.GAIT_SPEED,
        level,
        0.92,
        0.71,
        "m/s",
        LocalDate.of(2026, 11, 8),
        3,
        PatternQuality.OK,
        LocalDate.of(2026, 11, 9),
        "보행 속도 0.92 → 0.71 m/s, 3일째",
        replay);
  }

  private static EmrPatient patient() {
    return new EmrPatient(
        "P-0003",
        "ward-3",
        "환자",
        LocalDate.of(1941, 3, 2),
        "F",
        "305호",
        2,
        true,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
