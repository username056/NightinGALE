package com.ssafy.nightingale.positioning;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 새 위치가 끊긴 태그를 서버 수신 시각 기준으로 stale(3초, 마지막 좌표 유지)·unknown(30초, 좌표·구역 없음)으로 바꿔 {@code
 * position.updated} 로 보낸다(POS-02). 한 번 바꾼 뒤에는 새 위치가 올 때까지 다시 보내지 않는다. 위치 팀이 보낸 stale·unknown 도 같은
 * 규칙으로 더 나쁜 쪽으로만 바꾼다.
 *
 * <p>메모리만 훑으므로 공용 스케줄러에서 1초마다 돈다. 바꾸는 중에 새 위치가 오면({@code receivedAt} 이 달라짐) 그 태그는 건너뛴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PositionStateMonitor {

  private final LivePositions livePositions;
  private final RealtimePublisher realtimePublisher;
  private final NightingaleProperties props;

  @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
  void checkNow() {
    try {
      check(Instant.now());
    } catch (RuntimeException e) {
      log.error("position state check failed", e);
    }
  }

  /**
   * {@code now} 기준으로 끊긴 태그의 상태를 바꿔 보낸다.
   *
   * @return 보낸 메시지 수
   */
  public synchronized int check(Instant now) {
    int sent = 0;
    for (Map.Entry<String, Tracked> entry : livePositions.snapshot().entrySet()) {
      PositionUpdated changed = transition(entry.getKey(), entry.getValue(), now);
      if (changed == null) {
        continue;
      }
      try {
        realtimePublisher.broadcast(
            entry.getValue().wardCode(), MessageTypes.POSITION_UPDATED, changed);
        sent++;
      } catch (RuntimeException e) {
        log.error("position state publish failed target={}", entry.getKey(), e);
      }
    }
    return sent;
  }

  /** 바꿀 게 있으면 메모리를 고치고 바뀐 위치를 돌려준다. 없으면 null */
  private PositionUpdated transition(String tagCode, Tracked seen, Instant now) {
    PositionState target = targetState(seen, now);
    if (target == null) {
      return null;
    }
    Tracked after =
        livePositions.compute(
            tagCode,
            before -> {
              if (before == null || !before.receivedAt().equals(seen.receivedAt())) {
                return before; // 그 사이 새 위치가 왔다
              }
              return new Tracked(
                  withState(before.last(), target), before.receivedAt(), now, before.wardCode());
            });
    return after != null && after.last().state() == target && after.lastBroadcastAt().equals(now)
        ? after.last()
        : null;
  }

  /** 지금 상태에서 바꿔야 할 상태. 바꿀 게 없으면 null */
  private PositionState targetState(Tracked seen, Instant now) {
    PositionState state = seen.last().state();
    if (state == PositionState.UNKNOWN) {
      return null;
    }
    Instant receivedAt = seen.receivedAt();
    if (now.isAfter(receivedAt.plus(props.positioning().unknownAfter()))) {
      return PositionState.UNKNOWN;
    }
    if (state != PositionState.STALE
        && now.isAfter(receivedAt.plus(props.positioning().staleAfter()))) {
      return PositionState.STALE;
    }
    return null;
  }

  /** unknown 이면 좌표·구역을 비우고, stale 이면 마지막 좌표를 그대로 둔다 */
  private static PositionUpdated withState(PositionUpdated last, PositionState state) {
    boolean unknown = state == PositionState.UNKNOWN;
    return new PositionUpdated(
        last.targetId(),
        last.targetKind(),
        last.emrPatientId(),
        unknown ? null : last.x(),
        unknown ? null : last.y(),
        unknown ? null : last.zoneId(),
        state,
        last.measuredAt(),
        last.replay());
  }
}
