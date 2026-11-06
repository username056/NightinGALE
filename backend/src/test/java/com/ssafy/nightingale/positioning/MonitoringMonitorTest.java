package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.positioning.PositionTestSupport.Sent;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * 감시 공백 판단(POS-07): 명단의 환자마다 위치·태그로 감시 중/안 됨을 정하고, 바뀐 것만 {@code monitoring.changed} 로 보낸다. 명단은 메모리에
 * 있는 병동만 보고, DB 는 위치가 없는 환자에게만 묻는다. Docker 불필요.
 */
class MonitoringMonitorTest {

  private static final String WARD = "ward-3";
  private static final Instant T0 = Instant.parse("2026-11-06T01:00:00Z");

  private final EmrPatientService emr = mock(EmrPatientService.class);
  private final PatientLinkService links = mock(PatientLinkService.class);
  private final LivePositions livePositions = new LivePositions();
  private final MonitoringStates states = new MonitoringStates();
  private final Recorder recorder = new Recorder();
  private final MonitoringMonitor monitor =
      new MonitoringMonitor(emr, links, livePositions, states, recorder);

  @Test
  void aPatientWhoseTagStopsIsNotMonitoredAfterUnknownAndMonitoredAgainWhenItReturns() {
    roster(WARD, "P-0001");
    position("tag-1", "P-0001", PositionState.VALID, T0);

    assertThat(monitor.check(T0)).as("처음 보는 감시 중 환자는 알리지 않는다").isZero();
    assertThat(states.of("P-0001"))
        .map(MonitoringStates.Entry::status)
        .contains(MonitoringStatus.MONITORING);

    position("tag-1", "P-0001", PositionState.STALE, T0);
    assertThat(monitor.check(T0.plusSeconds(4))).as("stale 은 아직 감시 중").isZero();

    position("tag-1", "P-0001", PositionState.UNKNOWN, T0);
    Instant t31 = T0.plusSeconds(31);
    assertThat(monitor.check(t31)).isEqualTo(1);
    MonitoringChanged gone = lastSent();
    assertThat(gone.emrPatientId()).isEqualTo("P-0001");
    assertThat(gone.status()).isEqualTo(MonitoringStatus.NOT_MONITORING);
    assertThat(gone.reason()).isEqualTo(MonitoringReason.POSITION_UNKNOWN);
    assertThat(gone.since()).isEqualTo(t31);
    assertThat(recorder.sent.getLast().wardId()).isEqualTo(WARD);
    assertThat(recorder.sent.getLast().type()).isEqualTo(MessageTypes.MONITORING_CHANGED);

    assertThat(monitor.check(T0.plusSeconds(60))).as("같은 상태는 다시 보내지 않는다").isZero();
    assertThat(states.of("P-0001")).map(MonitoringStates.Entry::since).contains(t31);

    position("tag-1", "P-0001", PositionState.VALID, T0.plusSeconds(90));
    Instant t90 = T0.plusSeconds(90);
    assertThat(monitor.check(t90)).isEqualTo(1);
    MonitoringChanged back = lastSent();
    assertThat(back.status()).isEqualTo(MonitoringStatus.MONITORING);
    assertThat(back.reason()).isNull();
    assertThat(back.since()).isEqualTo(t90);
    then(links).should(never()).tagOf(anyString());
  }

  @Test
  void patientsWithoutAnyPositionAreJudgedByTheirTagLink() {
    roster(WARD, "P-0001", "P-0002");
    given(links.tagOf("P-0001")).willReturn(Optional.of("tag-1"));
    given(links.tagOf("P-0002")).willReturn(Optional.empty());

    assertThat(monitor.check(T0)).isEqualTo(2);
    assertThat(recorder.sent)
        .extracting(s -> ((MonitoringChanged) s.payload()))
        .extracting(MonitoringChanged::emrPatientId, MonitoringChanged::reason)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("P-0001", MonitoringReason.POSITION_UNKNOWN),
            org.assertj.core.groups.Tuple.tuple("P-0002", MonitoringReason.TAG_UNLINKED));

    // 태그를 달아 주면 이유가 바뀐다
    given(links.tagOf("P-0002")).willReturn(Optional.of("tag-2"));
    assertThat(monitor.check(T0.plusSeconds(1))).isEqualTo(1);
    assertThat(lastSent().emrPatientId()).isEqualTo("P-0002");
    assertThat(lastSent().reason()).isEqualTo(MonitoringReason.POSITION_UNKNOWN);

    // 위치가 오기 시작하면 감시 중. 그 뒤로는 DB 에 묻지 않는다
    position("tag-2", "P-0002", PositionState.VALID, T0.plusSeconds(2));
    assertThat(monitor.check(T0.plusSeconds(2))).isEqualTo(1);
    assertThat(lastSent().status()).isEqualTo(MonitoringStatus.MONITORING);
    then(links).should(org.mockito.Mockito.times(2)).tagOf("P-0002");
    monitor.check(T0.plusSeconds(3));
    then(links).should(org.mockito.Mockito.times(2)).tagOf("P-0002");
  }

  @Test
  void onlyWardsAlreadyInMemoryAreLookedAtAndEmrIsNeverCalled() {
    given(emr.cachedRosters()).willReturn(Map.of());

    assertThat(monitor.check(T0)).isZero();
    then(emr).should(never()).listAdmitted(anyString());
    then(emr).should(never()).roster(anyString());
    then(links).should(never()).tagOf(anyString());
  }

  @Test
  void aDischargedPatientIsForgottenSilently() {
    roster(WARD, "P-0001");
    given(links.tagOf("P-0001")).willReturn(Optional.empty());
    assertThat(monitor.check(T0)).isEqualTo(1);

    roster(WARD);
    assertThat(monitor.check(T0.plusSeconds(1))).isZero();
    assertThat(states.of("P-0001")).isEmpty();
    assertThat(states.byWard(WARD)).isEmpty();
  }

  @Test
  void aTransferredUnmonitoredPatientIsSentOnceToTheNewWardWithTheSameSince() {
    roster(WARD, "P-0001");
    given(links.tagOf("P-0001")).willReturn(Optional.empty());
    monitor.check(T0);

    given(emr.cachedRosters()).willReturn(Map.of(WARD, List.of(), "ward-4", patients("P-0001")));
    assertThat(monitor.check(T0.plusSeconds(1))).as("새 병동 화면이 알 수 있게 한 번 보낸다").isEqualTo(1);
    assertThat(recorder.sent.getLast().wardId()).isEqualTo("ward-4");
    assertThat(lastSent().reason()).isEqualTo(MonitoringReason.TAG_UNLINKED);
    assertThat(lastSent().since()).as("상태 시작 시각은 그대로").isEqualTo(T0);
    assertThat(states.byWard(WARD)).isEmpty();
    assertThat(states.byWard("ward-4"))
        .singleElement()
        .satisfies(
            c -> {
              assertThat(c.emrPatientId()).isEqualTo("P-0001");
              assertThat(c.since()).isEqualTo(T0);
            });
    assertThat(monitor.check(T0.plusSeconds(2))).as("그 뒤로는 다시 보내지 않는다").isZero();
  }

  @Test
  void aTransferredMonitoredPatientMovesSilently() {
    roster(WARD, "P-0001");
    position("tag-1", "P-0001", PositionState.VALID, T0);
    monitor.check(T0);

    given(emr.cachedRosters()).willReturn(Map.of(WARD, List.of(), "ward-4", patients("P-0001")));
    assertThat(monitor.check(T0.plusSeconds(1))).as("감시 중이면 알릴 게 없다").isZero();
    assertThat(states.byWard("ward-4")).singleElement();
    assertThat(recorder.sent).isEmpty();
  }

  @Test
  void aFailedPublishOnTransferKeepsTheOldWardAndRetries() {
    roster(WARD, "P-0001");
    given(links.tagOf("P-0001")).willReturn(Optional.empty());
    monitor.check(T0);
    RealtimePublisher flaky =
        new RealtimePublisher() {
          boolean failed;

          @Override
          public void broadcast(String wardId, String type, Object payload) {
            if (!failed) {
              failed = true;
              throw new IllegalStateException("channel down");
            }
            recorder.broadcast(wardId, type, payload);
          }

          @Override
          public long currentSeq(String wardId) {
            return 0;
          }
        };
    MonitoringMonitor flakyMonitor =
        new MonitoringMonitor(emr, links, livePositions, states, flaky);

    given(emr.cachedRosters()).willReturn(Map.of(WARD, List.of(), "ward-4", patients("P-0001")));
    assertThat(flakyMonitor.check(T0.plusSeconds(1))).isZero();
    assertThat(states.of("P-0001")).map(MonitoringStates.Entry::wardCode).contains(WARD);
    assertThat(flakyMonitor.check(T0.plusSeconds(2))).isEqualTo(1);
    assertThat(states.of("P-0001")).map(MonitoringStates.Entry::wardCode).contains("ward-4");
  }

  @Test
  void byWardListsEveryJudgedPatientInIdOrder() {
    roster(WARD, "P-0002", "P-0001");
    position("tag-1", "P-0001", PositionState.VALID, T0);
    given(links.tagOf("P-0002")).willReturn(Optional.empty());
    monitor.check(T0);

    assertThat(states.byWard(WARD))
        .extracting(MonitoringChanged::emrPatientId, MonitoringChanged::status)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("P-0001", MonitoringStatus.MONITORING),
            org.assertj.core.groups.Tuple.tuple("P-0002", MonitoringStatus.NOT_MONITORING));
    assertThat(states.byWard("ward-4")).isEmpty();
  }

  @Test
  void aFailedPublishIsRetriedNextRound() {
    roster(WARD, "P-0001");
    given(links.tagOf("P-0001")).willReturn(Optional.empty());
    RealtimePublisher flaky =
        new RealtimePublisher() {
          boolean failed;

          @Override
          public void broadcast(String wardId, String type, Object payload) {
            if (!failed) {
              failed = true;
              throw new IllegalStateException("channel down");
            }
            recorder.broadcast(wardId, type, payload);
          }

          @Override
          public long currentSeq(String wardId) {
            return 0;
          }
        };
    MonitoringMonitor flakyMonitor =
        new MonitoringMonitor(emr, links, livePositions, states, flaky);

    assertThat(flakyMonitor.check(T0)).isZero();
    assertThat(states.of("P-0001")).as("못 보냈으면 메모리도 두지 않는다").isEmpty();
    assertThat(flakyMonitor.check(T0.plusSeconds(1))).isEqualTo(1);
    assertThat(lastSent().since()).isEqualTo(T0.plusSeconds(1));
  }

  @Test
  void aDbFailureForOnePatientDoesNotStopTheOthers() {
    roster(WARD, "P-0001", "P-0002");
    given(links.tagOf("P-0001")).willThrow(new DataAccessResourceFailureException("db down"));
    given(links.tagOf("P-0002")).willReturn(Optional.empty());

    assertThat(monitor.check(T0)).isEqualTo(1);
    assertThat(lastSent().emrPatientId()).isEqualTo("P-0002");
    assertThat(states.of("P-0001")).as("판단 못 한 환자는 다음 바퀴에 다시 본다").isEmpty();
  }

  @Test
  void theSchedulerEntrySwallowsErrors() {
    given(emr.cachedRosters()).willThrow(new IllegalStateException("boom"));
    org.assertj.core.api.Assertions.assertThatCode(monitor::checkNow).doesNotThrowAnyException();
  }

  private void roster(String wardCode, String... emrPatientIds) {
    given(emr.cachedRosters()).willReturn(Map.of(wardCode, patients(emrPatientIds)));
  }

  private static List<EmrPatient> patients(String... emrPatientIds) {
    return java.util.Arrays.stream(emrPatientIds)
        .map(
            id ->
                new EmrPatient(
                    id,
                    WARD,
                    "환자 " + id,
                    LocalDate.of(1950, 1, 1),
                    "F",
                    "305",
                    1,
                    false,
                    null,
                    LocalDate.of(2026, 11, 1),
                    EmrPatientStatus.ADMITTED,
                    T0))
        .toList();
  }

  /** 수신·감시가 메모리에 두는 것과 같은 모양으로 태그 위치를 넣는다 */
  private void position(String tag, String emrPatientId, PositionState state, Instant receivedAt) {
    boolean unknown = state == PositionState.UNKNOWN;
    PositionUpdated last =
        new PositionUpdated(
            tag,
            TargetKind.PATIENT_TAG,
            emrPatientId,
            unknown ? null : 1.0,
            unknown ? null : 1.0,
            unknown ? null : "corridor",
            state,
            Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
            false);
    livePositions.compute(tag, before -> new Tracked(last, receivedAt, receivedAt, WARD));
  }

  private MonitoringChanged lastSent() {
    Sent sent = recorder.sent.getLast();
    return (MonitoringChanged) sent.payload();
  }
}
