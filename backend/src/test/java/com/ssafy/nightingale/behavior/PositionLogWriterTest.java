package com.ssafy.nightingale.behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 위치 이력 저장(설계 3.1): 메모리의 마지막 위치를 1초마다 읽어 valid·degraded 만, 이동 중 1초·정지 중 10초에 하나씩 넣는다. 시각이 뒤로 가면 새로
 * 시작. Docker 불필요.
 */
class PositionLogWriterTest {

  private static final Instant T0 = Instant.parse("2026-11-08T03:00:00Z");
  private static final String TAG = "patient-tag-01";
  private static final UUID DEVICE = UUID.randomUUID();

  private final LivePositions live = new LivePositions();
  private final DeviceService devices = mock(DeviceService.class);
  private final PositionLogRepository repository = mock(PositionLogRepository.class);

  @Test
  @SuppressWarnings("unchecked")
  void storesNewValidPositionsAndSkipsRepeatsAndStale() {
    PositionLogWriter writer = writer(true);
    track(1.0, 1.0, T0, PositionState.VALID);
    assertThat(writer.poll()).isEqualTo(1);

    // 새 수신이 없어 같은 위치 그대로면 다시 넣지 않는다
    assertThat(writer.poll()).isZero();

    // 수신이 끊겨 stale 로 바뀐 좌표는 넣지 않는다
    track(1.0, 1.0, T0.plusSeconds(5), PositionState.STALE);
    assertThat(writer.poll()).isZero();

    // 1초 뒤 0.3 m 넘게 움직인 valid 위치는 넣는다
    track(2.0, 1.0, T0.plusSeconds(1), PositionState.VALID);
    assertThat(writer.poll()).isEqualTo(1);

    ArgumentCaptor<List<PositionLogRow>> rows = ArgumentCaptor.forClass(List.class);
    verify(repository, times(2)).insertAll(rows.capture());
    PositionLogRow first = rows.getAllValues().get(0).get(0);
    assertThat(first.deviceId()).isEqualTo(DEVICE);
    assertThat(first.measuredAt()).isEqualTo(T0);
    assertThat(first.valid()).isTrue();
    assertThat(first.zoneId()).isEqualTo("room-221-a");
    assertThat(rows.getAllValues().get(1).get(0).x()).isEqualTo(2.0);
  }

  @Test
  @SuppressWarnings("unchecked")
  void degradedIsStoredAsNotValid() {
    PositionLogWriter writer = writer(true);
    track(1.0, 1.0, T0, PositionState.DEGRADED);
    assertThat(writer.poll()).isEqualTo(1);

    ArgumentCaptor<List<PositionLogRow>> rows = ArgumentCaptor.forClass(List.class);
    verify(repository).insertAll(rows.capture());
    assertThat(rows.getValue().get(0).valid()).isFalse();
  }

  @Test
  void disabledWritesNothing() {
    PositionLogWriter writer = writer(false);
    track(1.0, 1.0, T0, PositionState.VALID);

    assertThat(writer.poll()).isZero();
    verify(repository, never()).insertAll(anyList());
  }

  // --- 저장 빈도 규칙 ---

  @Test
  void firstPositionIsAlwaysStored() {
    assertThat(PositionLogWriter.shouldStore(null, 1, 1, T0)).isTrue();
  }

  @Test
  void movingTagIsStoredEverySecond() {
    PositionLogWriter.Stored prev = new PositionLogWriter.Stored(1.0, 1.0, T0);

    assertThat(PositionLogWriter.shouldStore(prev, 1.5, 1.0, T0.plusMillis(500))).isFalse();
    assertThat(PositionLogWriter.shouldStore(prev, 1.5, 1.0, T0.plusSeconds(1))).isTrue();
  }

  @Test
  void restingTagIsStoredEveryTenSeconds() {
    PositionLogWriter.Stored prev = new PositionLogWriter.Stored(1.0, 1.0, T0);

    assertThat(PositionLogWriter.shouldStore(prev, 1.1, 1.05, T0.plusSeconds(9))).isFalse();
    assertThat(PositionLogWriter.shouldStore(prev, 1.1, 1.05, T0.plusSeconds(10))).isTrue();
  }

  @Test
  void timeGoingBackwardsStartsOver() {
    PositionLogWriter.Stored prev = new PositionLogWriter.Stored(1.0, 1.0, T0);

    assertThat(PositionLogWriter.shouldStore(prev, 1.0, 1.0, T0.minusSeconds(3600))).isTrue();
  }

  private PositionLogWriter writer(boolean enabled) {
    Device device = mock(Device.class);
    when(device.getId()).thenReturn(DEVICE);
    when(devices.findByCode(TAG)).thenReturn(Optional.of(device));
    return new PositionLogWriter(live, devices, repository, props(enabled));
  }

  /** 수신이 메모리에 넣은 것처럼 마지막 위치를 바꾼다 */
  private void track(double x, double y, Instant at, PositionState state) {
    PositionUpdated p =
        new PositionUpdated(
            TAG, TargetKind.PATIENT_TAG, "P-0003", x, y, "room-221-a", state, at, false);
    live.compute(TAG, before -> new Tracked(p, at, at, "ward-3"));
  }

  private static BehaviorProperties props(boolean enabled) {
    return new BehaviorProperties(
        enabled, ZoneId.of("Asia/Seoul"), "0 0 2 * * *", Duration.ofDays(30), false, 2.5, 14, 7);
  }
}
