package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * 새 위치가 끊기면 수신 시각 기준 3초 뒤 stale(좌표 유지), 30초 뒤 unknown(좌표·구역 없음)으로 한 번씩만 보내고, 새 위치가 오면 처음부터 다시 센다.
 * Docker 불필요.
 */
class PositionStateMonitorTest {

  private static final String TAG = "patient-tag-01";

  private final LivePositions livePositions = new LivePositions();
  private final Recorder recorder = new Recorder();
  private final PositionStateMonitor monitor =
      new PositionStateMonitor(livePositions, recorder, PositionTestSupport.props(null));

  @Test
  void staleAfter3sThenUnknownAfter30sEachSentOnce() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(valid(3.12, 1.80), t0);

    assertThat(monitor.check(t0.plusSeconds(2))).as("3초 전에는 그대로").isZero();
    assertThat(monitor.check(t0.plusMillis(3_100))).isEqualTo(1);
    PositionUpdated stale = recorder.positionsFor(TAG).getLast();
    assertThat(stale.state()).isEqualTo(PositionState.STALE);
    assertThat(stale.x()).as("stale 은 마지막 좌표를 유지").isEqualTo(3.12);
    assertThat(stale.zoneId()).isEqualTo("corridor");
    assertThat(stale.measuredAt())
        .isEqualTo(Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS));

    assertThat(monitor.check(t0.plusSeconds(10))).as("stale 은 한 번만").isZero();
    assertThat(monitor.check(t0.plusSeconds(29))).isZero();
    assertThat(monitor.check(t0.plusMillis(30_100))).isEqualTo(1);
    PositionUpdated unknown = recorder.positionsFor(TAG).getLast();
    assertThat(unknown.state()).isEqualTo(PositionState.UNKNOWN);
    assertThat(unknown.x()).isNull();
    assertThat(unknown.y()).isNull();
    assertThat(unknown.zoneId()).isNull();

    assertThat(monitor.check(t0.plusSeconds(600))).as("unknown 뒤에는 더 보내지 않음").isZero();
    assertThat(recorder.sent)
        .hasSize(2)
        .allSatisfy(
            s -> {
              assertThat(s.wardId()).isEqualTo("ward-3");
              assertThat(s.type()).isEqualTo(MessageTypes.POSITION_UPDATED);
            });
    assertThat(livePositions.lastOf(TAG))
        .map(PositionUpdated::state)
        .contains(PositionState.UNKNOWN);
  }

  @Test
  void aTagSilentForOver30sGoesStraightToUnknown() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(valid(1, 1), t0);

    assertThat(monitor.check(t0.plusSeconds(31))).isEqualTo(1);
    assertThat(recorder.positionsFor(TAG).getLast().state()).isEqualTo(PositionState.UNKNOWN);
  }

  @Test
  void aNewPositionResetsTheClock() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(valid(1, 1), t0);
    monitor.check(t0.plusSeconds(4));
    assertThat(livePositions.lastOf(TAG)).map(PositionUpdated::state).contains(PositionState.STALE);

    put(valid(2, 2), t0.plusSeconds(5));
    assertThat(monitor.check(t0.plusSeconds(7))).as("새 위치 뒤 2초는 그대로").isZero();
    assertThat(monitor.check(t0.plusSeconds(9))).as("새 위치 뒤 3초가 지나면 다시 stale").isEqualTo(1);
    assertThat(recorder.positionsFor(TAG).getLast().x()).isEqualTo(2.0);
  }

  @Test
  void stateReportedByThePositioningTeamOnlyGetsWorse() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(
        new PositionUpdated(
            TAG,
            TargetKind.PATIENT_TAG,
            null,
            1.0,
            1.0,
            "corridor",
            PositionState.STALE,
            Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
            false),
        t0);

    assertThat(monitor.check(t0.plusSeconds(10))).as("이미 stale 이면 다시 보내지 않음").isZero();
    assertThat(monitor.check(t0.plusSeconds(31))).isEqualTo(1);
    assertThat(recorder.positionsFor(TAG).getLast().state()).isEqualTo(PositionState.UNKNOWN);
  }

  @Test
  void replayFlagIsKeptOnTransitions() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(
        new PositionUpdated(
            TAG,
            TargetKind.PATIENT_TAG,
            "P-0003",
            1.0,
            1.0,
            "corridor",
            PositionState.VALID,
            Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
            true),
        t0);

    monitor.check(t0.plusSeconds(4));
    PositionUpdated stale = recorder.positionsFor(TAG).getLast();
    assertThat(stale.replay()).isTrue();
    assertThat(stale.emrPatientId()).isEqualTo("P-0003");
  }

  @Test
  void degradedIsTreatedLikeValidForStale() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(
        new PositionUpdated(
            TAG,
            TargetKind.PATIENT_TAG,
            null,
            1.0,
            1.0,
            "corridor",
            PositionState.DEGRADED,
            Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
            false),
        t0);

    assertThat(monitor.check(t0.plusSeconds(2))).isZero();
    assertThat(monitor.check(t0.plusSeconds(4))).isEqualTo(1);
    assertThat(recorder.positionsFor(TAG).getLast().state()).isEqualTo(PositionState.STALE);
  }

  @Test
  void onlyOverdueTagsChangeAndEachGoesToItsOwnWard() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    livePositions.compute("tag-a", b -> new Tracked(validFor("tag-a"), t0, t0, "ward-3"));
    livePositions.compute(
        "tag-b",
        b -> new Tracked(validFor("tag-b"), t0.plusSeconds(2), t0.plusSeconds(2), "ward-4"));
    livePositions.compute(
        "tag-c",
        b -> new Tracked(validFor("tag-c"), t0.minusSeconds(40), t0.minusSeconds(40), "ward-4"));

    assertThat(monitor.check(t0.plusSeconds(4))).isEqualTo(2);
    assertThat(recorder.sent)
        .extracting(
            s ->
                ((PositionUpdated) s.payload()).targetId()
                    + "/"
                    + s.wardId()
                    + "/"
                    + ((PositionUpdated) s.payload()).state())
        .containsExactlyInAnyOrder("tag-a/ward-3/STALE", "tag-c/ward-4/UNKNOWN");
    assertThat(livePositions.lastOf("tag-b"))
        .map(PositionUpdated::state)
        .contains(PositionState.VALID);
    assertThat(livePositions.byWard("ward-4")).hasSize(2);
  }

  @Test
  void aFailingChannelForOneTagDoesNotStopTheOthers() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    RealtimePublisher flaky =
        new RealtimePublisher() {
          @Override
          public void broadcast(String wardId, String type, Object payload) {
            if (((PositionUpdated) payload).targetId().equals("tag-a")) {
              throw new IllegalStateException("channel down");
            }
            recorder.broadcast(wardId, type, payload);
          }

          @Override
          public long currentSeq(String wardId) {
            return 0;
          }
        };
    PositionStateMonitor flakyMonitor =
        new PositionStateMonitor(livePositions, flaky, PositionTestSupport.props(null));
    livePositions.compute("tag-a", b -> new Tracked(validFor("tag-a"), t0, t0, "ward-3"));
    livePositions.compute("tag-b", b -> new Tracked(validFor("tag-b"), t0, t0, "ward-3"));

    assertThat(flakyMonitor.check(t0.plusSeconds(4))).as("실패한 건은 세지 않는다").isEqualTo(1);
    assertThat(recorder.positionsFor("tag-b")).hasSize(1);
    assertThat(livePositions.lastOf("tag-a"))
        .as("메모리는 바뀌었고 30초 뒤 unknown 으로 다시 시도된다")
        .map(PositionUpdated::state)
        .contains(PositionState.STALE);
    assertThat(flakyMonitor.check(t0.plusSeconds(10))).isZero();
  }

  @Test
  void aPositionArrivingDuringTheCheckIsNotOverwritten() {
    Instant t0 = Instant.parse("2026-11-04T01:00:00Z");
    put(valid(1, 1), t0);
    // 감시가 스냅샷을 뜬 뒤, 바꾸기 전에 새 위치가 들어온 상황을 흉내 낸다: receivedAt 이 달라지면 건너뛴다
    RealtimePublisher racing =
        new RealtimePublisher() {
          @Override
          public void broadcast(String wardId, String type, Object payload) {
            recorder.broadcast(wardId, type, payload);
          }

          @Override
          public long currentSeq(String wardId) {
            return 0;
          }
        };
    LivePositions racingStore =
        new LivePositions() {
          private boolean first = true;

          @Override
          public java.util.Map<String, Tracked> snapshot() {
            java.util.Map<String, Tracked> snap = super.snapshot();
            if (first) {
              first = false;
              // 스냅샷 직후 새 위치 도착
              compute(
                  TAG,
                  b -> new Tracked(valid(9, 9), t0.plusSeconds(5), t0.plusSeconds(5), "ward-3"));
            }
            return snap;
          }
        };
    racingStore.compute(TAG, b -> new Tracked(valid(1, 1), t0, t0, "ward-3"));
    PositionStateMonitor racingMonitor =
        new PositionStateMonitor(racingStore, racing, PositionTestSupport.props(null));

    assertThat(racingMonitor.check(t0.plusSeconds(4))).isZero();
    assertThat(racingStore.lastOf(TAG)).map(PositionUpdated::x).contains(9.0);
    assertThat(racingStore.lastOf(TAG)).map(PositionUpdated::state).contains(PositionState.VALID);
  }

  private static PositionUpdated validFor(String tag) {
    return new PositionUpdated(
        tag,
        TargetKind.PATIENT_TAG,
        null,
        1.0,
        1.0,
        "corridor",
        PositionState.VALID,
        Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
        false);
  }

  private static PositionUpdated valid(double x, double y) {
    return new PositionUpdated(
        TAG,
        TargetKind.PATIENT_TAG,
        null,
        x,
        y,
        "corridor",
        PositionState.VALID,
        Instant.ofEpochMilli(PositionTestSupport.MEASURED_AT_MS),
        false);
  }

  /** 수신 서비스가 넣는 것과 같은 모양으로 넣는다(받자마자 보낸 상태) */
  private void put(PositionUpdated position, Instant receivedAt) {
    livePositions.compute(TAG, before -> new Tracked(position, receivedAt, receivedAt, "ward-3"));
  }
}
