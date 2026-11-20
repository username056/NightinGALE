package com.ssafy.nightingale.fall.detect;

import static com.ssafy.nightingale.fall.detect.FallTestData.score;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 연속 판정(2창)과 반복 경보 묶기(5초). 규칙은 ai/Fall/model/evaluate.py 와 같다. Docker 불필요 */
class FallAlarmTrackerTest {

  private static final Instant T0 = Instant.parse("2026-11-03T05:00:00Z");

  private final FallAlarmTracker tracker =
      new FallAlarmTracker("patient-tag-01", 2, Duration.ofSeconds(5));

  @Test
  void oneHighWindowIsNotEnough() {
    assertThat(tracker.onWindow(window(100, 0), "b1", score(0.9))).isEmpty();
    assertThat(tracker.onWindow(window(110, 200), "b1", score(0.1))).isEmpty();
  }

  @Test
  void twoHighWindowsInARowRaiseANewAlarm() {
    tracker.onWindow(window(100, 0), "b1", score(0.95, "ACCEL_CHANGE"));
    Optional<FallAlarm> alarm =
        tracker.onWindow(window(110, 200), "b1", score(0.8, "LOW_MOTION_AFTER"));

    assertThat(alarm)
        .hasValueSatisfying(
            a -> {
              assertThat(a.alertId()).isNull();
              assertThat(a.eventId()).isEqualTo("patient-tag-01:b1:110");
              assertThat(a.firstWindowEndAt()).isEqualTo(T0.plusMillis(200));
              assertThat(a.nAlarms()).isEqualTo(1);
              assertThat(a.score()).isEqualTo(0.95);
              assertThat(a.evidence()).containsExactly("ACCEL_CHANGE", "LOW_MOTION_AFTER");
            });
  }

  @Test
  void firstWindowAfterABreakCountsTowardsTheRun() {
    tracker.onWindow(window(100, 0, false), "b1", score(0.9));

    assertThat(tracker.onWindow(window(110, 200), "b1", score(0.9))).isPresent();
  }

  @Test
  void missingWindowBreaksTheRun() {
    tracker.onWindow(window(100, 0), "b1", score(0.9));
    tracker.onWindow(window(110, 200), "b1", null);

    assertThat(tracker.onWindow(window(120, 400), "b1", score(0.9))).isEmpty();
  }

  @Test
  void brokenStreamBreaksTheRun() {
    tracker.onWindow(window(100, 0), "b1", score(0.9));

    assertThat(tracker.onWindow(window(110, 200, false), "b1", score(0.9))).isEmpty();
  }

  @Test
  void ringingAgainWithinFiveSecondsUpdatesTheSameAlarm() {
    tracker.onWindow(window(100, 0), "b1", score(0.7, "ACCEL_CHANGE"));
    tracker.onWindow(window(110, 200), "b1", score(0.7, "ACCEL_CHANGE"));
    UUID alertId = UUID.randomUUID();
    tracker.bind(alertId);

    Optional<FallAlarm> next =
        tracker.onWindow(window(120, 400), "b1", score(0.99, "LOW_MOTION_AFTER"));

    assertThat(next)
        .hasValueSatisfying(
            a -> {
              assertThat(a.alertId()).isEqualTo(alertId);
              assertThat(a.eventId()).isEqualTo("patient-tag-01:b1:110");
              assertThat(a.nAlarms()).isEqualTo(2);
              assertThat(a.score()).isEqualTo(0.99);
              assertThat(a.lastWindowEndAt()).isEqualTo(T0.plusMillis(400));
              assertThat(a.evidence()).containsExactly("ACCEL_CHANGE", "LOW_MOTION_AFTER");
            });
  }

  @Test
  void ringingAfterFiveSecondsIsANewAlarm() {
    tracker.onWindow(window(100, 0), "b1", score(0.9));
    tracker.onWindow(window(110, 200), "b1", score(0.9));
    tracker.bind(UUID.randomUUID());
    tracker.onWindow(window(120, 400), "b1", score(0.1));

    tracker.onWindow(window(500, 5_400), "b1", score(0.9));
    Optional<FallAlarm> later = tracker.onWindow(window(510, 5_600), "b1", score(0.9));

    assertThat(later)
        .hasValueSatisfying(
            a -> {
              assertThat(a.alertId()).isNull();
              assertThat(a.eventId()).isEqualTo("patient-tag-01:b1:510");
              assertThat(a.nAlarms()).isEqualTo(1);
            });
  }

  @Test
  void restartBeginsANewEventAtThisWindow() {
    tracker.onWindow(window(100, 0), "b1", score(0.9));
    tracker.onWindow(window(110, 200), "b1", score(0.9));
    tracker.bind(UUID.randomUUID());

    FallAlarm fresh = tracker.restart(window(120, 400), "b1", score(0.9));

    assertThat(fresh.alertId()).isNull();
    assertThat(fresh.eventId()).isEqualTo("patient-tag-01:b1:120");
    assertThat(fresh.nAlarms()).isEqualTo(1);
  }

  @Test
  void unsavedAlarmStaysUntilItIsBound() {
    tracker.onWindow(window(100, 0), "b1", score(0.9));
    tracker.onWindow(window(110, 200), "b1", score(0.9));

    assertThat(tracker.unsaved()).isPresent();
    tracker.bind(UUID.randomUUID());
    assertThat(tracker.unsaved()).isEmpty();
  }

  @Test
  void payloadUsesTheAgreedCamelCaseKeys() {
    tracker.onWindow(window(100, 0), "b1", score(0.9, "ACCEL_CHANGE"));
    FallAlarm alarm = tracker.onWindow(window(110, 200), "b1", score(0.8)).orElseThrow();

    assertThat(alarm.payload())
        .containsEntry("modelVersion", "test-model")
        .containsEntry("score", 0.9)
        .containsEntry("threshold", 0.6)
        .containsEntry("firstWindowEndAt", "2026-11-03T05:00:00.200Z")
        .containsEntry("clockBasis", "server")
        .containsEntry("nAlarms", 1)
        .containsEntry("zoneId", null)
        .containsEntry("zoneState", "unknown")
        .containsEntry("radar", null)
        .containsKeys("lastWindowEndAt", "evidence", "zoneAgeMs", "accelQuality");
  }

  private static AccelWindow window(long endSeq, long endMs) {
    return window(endSeq, endMs, true);
  }

  private static AccelWindow window(long endSeq, long endMs, boolean continuous) {
    return new AccelWindow(List.of(), endSeq, T0.plusMillis(endMs), ClockBasis.SERVER, continuous);
  }
}
