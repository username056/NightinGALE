package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 메모리의 태그별 마지막 위치({@link LivePositions})를 1초마다 읽어 {@code position_log} 에 남긴다(설계 3.1).
 *
 * <p>위치 수신 코드({@code positioning})는 손대지 않는다. 수신이 메모리에 넣어 둔 마지막 위치를 밖에서 읽기만 하므로, 수신 스레드를 막지도 않고 수신 쪽
 * 규칙(환자 태그만, 모르는 태그·순서 뒤바뀜 버림)을 그대로 물려받는다.
 *
 * <ul>
 *   <li>저장 빈도: 마지막으로 저장한 위치에서 {@value #MOVE_M} m 이상 움직였으면 1초에 1개, 아니면 10초에 1개. 태그당 하루 2~3만 행
 *   <li>valid·degraded 만 저장한다. stale·unknown 은 좌표가 없거나 옛 좌표라 집계에 쓰지 않는다. 측정 시각이 지난번과 같으면 새 위치가 아니므로
 *       건너뛴다
 *   <li>한 바퀴에 모인 행을 한 번에 넣는다. DB 가 죽어 있으면 그 바퀴는 버리고 경고만 남긴다(위치 이력은 하루 집계용이라 몇 초 빠져도 된다)
 *   <li>{@code nightingale.behavior.enabled=false} 면 아무것도 하지 않는다
 * </ul>
 */
@Slf4j
@Component
public class PositionLogWriter {

  /** 이만큼 움직였으면 "이동 중"으로 보고 1초마다 남긴다 */
  static final double MOVE_M = 0.3;

  static final Duration MOVING_INTERVAL = Duration.ofSeconds(1);
  static final Duration RESTING_INTERVAL = Duration.ofSeconds(10);

  private final LivePositions livePositions;
  private final DeviceService deviceService;
  private final PositionLogRepository repository;
  private final boolean enabled;

  /** 태그 코드 → 마지막으로 저장한 위치. 저장 빈도 판단용 */
  private final Map<String, Stored> last = new ConcurrentHashMap<>();

  /** 태그 코드 → 장치 ID. 장치 코드는 바뀌지 않으므로 한 번 찾으면 그대로 둔다 */
  private final Map<String, UUID> deviceIds = new ConcurrentHashMap<>();

  public PositionLogWriter(
      LivePositions livePositions,
      DeviceService deviceService,
      PositionLogRepository repository,
      BehaviorProperties props) {
    this.livePositions = livePositions;
    this.deviceService = deviceService;
    this.repository = repository;
    this.enabled = props.enabled();
    if (!enabled) {
      log.info("nightingale.behavior.enabled is false, position_log is not written");
    }
  }

  @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
  void pollNow() {
    try {
      poll();
    } catch (RuntimeException e) {
      log.warn("position_log write failed, this round dropped", e);
    }
  }

  /**
   * 한 바퀴: 추적 중인 태그마다 새 위치면 저장 규칙에 따라 행을 모아 한 번에 넣는다.
   *
   * @return 넣은 행 수
   */
  int poll() {
    if (!enabled) {
      return 0;
    }
    List<PositionLogRow> rows = new ArrayList<>();
    for (Map.Entry<String, Tracked> entry : livePositions.snapshot().entrySet()) {
      String tagCode = entry.getKey();
      PositionUpdated position = entry.getValue().last();
      if (position.x() == null || position.y() == null) {
        continue;
      }
      if (position.state() != PositionState.VALID && position.state() != PositionState.DEGRADED) {
        continue;
      }
      Stored prev = last.get(tagCode);
      if (prev != null && prev.at().equals(position.measuredAt())) {
        continue; // 지난 바퀴와 같은 위치
      }
      if (!shouldStore(prev, position.x(), position.y(), position.measuredAt())) {
        continue;
      }
      UUID deviceId = deviceIdOf(tagCode);
      if (deviceId == null) {
        continue;
      }
      last.put(tagCode, new Stored(position.x(), position.y(), position.measuredAt()));
      rows.add(
          new PositionLogRow(
              deviceId,
              position.measuredAt(),
              position.x(),
              position.y(),
              position.zoneId(),
              position.state() == PositionState.VALID,
              position.replay()));
    }
    if (rows.isEmpty()) {
      return 0;
    }
    repository.insertAll(rows);
    return rows.size();
  }

  /**
   * 저장할지. 처음이거나 시각이 뒤로 갔으면(재생 뒤 실제 위치 등) 새로 시작한다. {@value #MOVE_M} m 이상 움직였으면 1초, 아니면 10초가 지났을 때
   */
  static boolean shouldStore(Stored prev, double x, double y, Instant at) {
    if (prev == null) {
      return true;
    }
    Duration since = Duration.between(prev.at(), at);
    if (since.isNegative()) {
      return true;
    }
    double moved = Math.hypot(x - prev.x(), y - prev.y());
    Duration interval = moved >= MOVE_M ? MOVING_INTERVAL : RESTING_INTERVAL;
    return since.compareTo(interval) >= 0;
  }

  /** 태그 코드의 장치 ID. 메모리에 있는 태그는 수신이 장치 테이블에서 확인한 것이라 보통 있다. 없으면 null(이번 바퀴는 건너뜀) */
  private UUID deviceIdOf(String tagCode) {
    UUID cached = deviceIds.get(tagCode);
    if (cached != null) {
      return cached;
    }
    UUID found = deviceService.findByCode(tagCode).map(Device::getId).orElse(null);
    if (found != null) {
      deviceIds.put(tagCode, found);
    }
    return found;
  }

  /** 마지막으로 저장한 위치 */
  record Stored(double x, double y, Instant at) {}
}
