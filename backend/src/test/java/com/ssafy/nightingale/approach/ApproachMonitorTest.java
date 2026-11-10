package com.ssafy.nightingale.approach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.nightingale.approach.ApproachAlertWriter.Kind;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import com.ssafy.nightingale.ward.service.LayoutService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 접근(문 3 m 안)과 진입(구역 안)을 따로 세는지, 재경보 30초가 둘 다에 걸리는지. 11/10 실험실에서 문과 병실을 2분 안에 오가 경보가 한 번만 난 상황을
 * 재현한다. 공통 도면 v4 의 관계자 외 출입 금지 구역 좌표를 쓴다. Docker 불필요.
 */
class ApproachMonitorTest {

  private static final Instant T0 = Instant.parse("2026-11-10T06:50:00Z");
  private static final String TAG = "patient-tag-01";

  /** 복도, 관계자 외 출입 금지 문 아래 1.3 m(반경 3 m 안) */
  private static final double[] NEAR_DOOR = {10.2, 9.3};

  /** 관계자 외 출입 금지 구역 안 */
  private static final double[] INSIDE = {9.8, 11.0};

  /** 305호 안쪽, 문에서 5 m 넘게 떨어짐(반경 밖) */
  private static final double[] FAR = {12.0, 5.0};

  private final LivePositions livePositions = new LivePositions();
  private final LayoutService layoutService = mock(LayoutService.class);
  private final ApproachAlertWriter writer = mock(ApproachAlertWriter.class);
  private ApproachMonitor monitor;

  @BeforeEach
  void setUp() {
    when(layoutService.active("ward-3")).thenReturn(layout());
    monitor =
        new ApproachMonitor(
            livePositions,
            layoutService,
            writer,
            new ApproachProperties(
                true, List.of("staff-only"), List.of("exit"), 2, 30, Duration.ofSeconds(60)));
  }

  @Test
  void approachThenEntryRaisesBothOnce() {
    // 문 앞 3초: 접근 경보 1회
    assertThat(walk(NEAR_DOOR, 0, 2)).isEqualTo(1);
    verifyRaised(Kind.APPROACH, 1);
    verifyRaised(Kind.ENTRY, 0);
    // 그대로 구역 안으로: 접근 에피소드가 이어지는 중이어도 진입 경보 1회
    assertThat(walk(INSIDE, 3, 8)).isEqualTo(1);
    verifyRaised(Kind.APPROACH, 1);
    verifyRaised(Kind.ENTRY, 1);
  }

  @Test
  void reentryWithinRearmIsQuietAndAfterRearmAlertsAgain() {
    walk(NEAR_DOOR, 0, 2);
    walk(INSIDE, 3, 8);
    // 병실로 20초 갔다가 다시 구역 안: 30초 안이라 같은 에피소드, 조용
    walk(FAR, 9, 28);
    assertThat(walk(INSIDE, 29, 40)).isZero();
    verifyRaised(Kind.APPROACH, 1);
    verifyRaised(Kind.ENTRY, 1);
    // 병실에 31초 넘게 있다가 바로 구역 안으로: 새 에피소드 → 진입 경보. 접근 판정은 구역 안에서 처음 차므로 내지 않는다
    walk(FAR, 41, 75);
    assertThat(walk(INSIDE, 76, 80)).isEqualTo(1);
    verifyRaised(Kind.APPROACH, 1);
    verifyRaised(Kind.ENTRY, 2);
  }

  @Test
  void appearingInsideRaisesOnlyEntry() {
    assertThat(walk(INSIDE, 0, 5)).isEqualTo(1);
    verifyRaised(Kind.ENTRY, 1);
    verifyRaised(Kind.APPROACH, 0);
  }

  @Test
  void staleOrUnknownPositionsAreIgnored() {
    for (int s = 0; s <= 5; s++) {
      place(INSIDE, s, PositionState.STALE);
      monitor.scan(T0.plusSeconds(s));
    }
    verifyRaised(Kind.ENTRY, 0);
    verifyRaised(Kind.APPROACH, 0);
  }

  /** from..to 초 동안 매초 같은 자리에 두고 한 바퀴씩 돈다. 만든 경보 수 합 */
  private int walk(double[] at, int fromSec, int toSec) {
    int raised = 0;
    for (int s = fromSec; s <= toSec; s++) {
      place(at, s, PositionState.DEGRADED);
      raised += monitor.scan(T0.plusSeconds(s));
    }
    return raised;
  }

  private void place(double[] at, int sec, PositionState state) {
    Instant t = T0.plusSeconds(sec);
    PositionUpdated p =
        new PositionUpdated(
            TAG, TargetKind.PATIENT_TAG, "P-0002", at[0], at[1], null, state, t, false);
    livePositions.compute(TAG, before -> new Tracked(p, t, t, "ward-3"));
  }

  private void verifyRaised(Kind kind, int n) {
    verify(writer, times(n))
        .raise(eq(kind), eq(TAG), any(), anyString(), any(), anyDouble(), any());
  }

  private static LayoutDocument layout() {
    List<List<Double>> staff =
        List.of(List.of(0.0, 10.6), List.of(11.35, 10.6), List.of(11.35, 13.6), List.of(0.0, 13.6));
    List<List<Double>> room305 =
        List.of(List.of(7.3, 0.0), List.of(14.6, 0.0), List.of(14.6, 8.1), List.of(7.3, 8.1));
    List<List<Double>> corridor =
        List.of(List.of(0.0, 8.1), List.of(19.5, 8.1), List.of(19.5, 10.6), List.of(0.0, 10.6));
    return new LayoutDocument(
        "lab-test",
        "m",
        List.of(-4.9, 0.0, 19.5, 13.6),
        List.of(
            new LayoutDocument.Zone("room-101", "room", "305호", "305호", room305),
            new LayoutDocument.Zone("corridor", "corridor", "복도", null, corridor),
            new LayoutDocument.Zone("staff-only", "room", "관계자 외 출입 금지", null, staff)),
        List.of(),
        new LayoutDocument.Plan(
            List.of(),
            List.of(
                new LayoutDocument.Opening(
                    "door-staff", List.of(9.05, 10.6), List.of(11.35, 10.6), "double", 1)),
            List.of(),
            List.of()),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        new LayoutSettings(1.5, 3.0, "22:00", "06:00"));
  }
}
