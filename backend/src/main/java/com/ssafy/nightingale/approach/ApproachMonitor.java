package com.ssafy.nightingale.approach;

import com.ssafy.nightingale.approach.ApproachAlertWriter.Kind;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import com.ssafy.nightingale.ward.service.LayoutService;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 위험 구역 접근·진입 감시(이탈 접근 경보). 1초마다 메모리의 태그별 마지막 위치({@link LivePositions})를 읽어, 위험 구역(관계자 외 출입
 * 금지·비상계단)에 대해 접근과 진입을 따로 판정한다.
 *
 * <ul>
 *   <li>접근: 출입문에서 접근 반경(배치 설정 {@code approachRadiusM}, 기본 3 m) 안에 연속 {@code dwellSeconds} 이상 →
 *       에피소드당 경보 1회({@link ApproachAlertWriter.Kind#APPROACH})
 *   <li>진입: 구역 안에 연속 {@code dwellSeconds} 이상 → 접근 에피소드와 별개로 1회({@link
 *       ApproachAlertWriter.Kind#ENTRY}). 접근 판정이 구역 안에서 처음 차면 접근 경보는 내지 않고 진입 경보만 낸다(한 번에 두 장 안 뜨게)
 *   <li>재경보: 반경(또는 구역)을 벗어나 {@code rearmSeconds} 가 지나야 새 에피소드({@link ApproachTracker})
 *   <li>수신 코드({@code positioning})와 배치 코드({@code ward})는 손대지 않고 읽기만 한다
 *   <li>병동 배치는 {@link LayoutService#active} 로 읽어 {@code layoutCacheTtl} 동안 둔다. 배치가 없는 병동은 감시하지 않는다
 *   <li>valid·degraded 위치만 본다. stale·unknown 은 옛 좌표라 판단하지 않는다
 * </ul>
 */
@Slf4j
@Component
public class ApproachMonitor {

  private final LivePositions livePositions;
  private final LayoutService layoutService;
  private final ApproachAlertWriter writer;
  private final ApproachProperties props;

  /** 출입문 접근 반경 안(구역 안 포함) */
  private final ApproachTracker approachTracker;

  /** 구역 안 */
  private final ApproachTracker entryTracker;

  /** 병동 코드 → 읽어 둔 위험 구역 기하. geometry 가 null 이면 배치가 없는 병동 */
  private final Map<String, CachedLayout> layouts = new ConcurrentHashMap<>();

  private record CachedLayout(RestrictedGeometry geometry, Instant loadedAt) {}

  public ApproachMonitor(
      LivePositions livePositions,
      LayoutService layoutService,
      ApproachAlertWriter writer,
      ApproachProperties props) {
    this.livePositions = livePositions;
    this.layoutService = layoutService;
    this.writer = writer;
    this.props = props;
    this.approachTracker = new ApproachTracker(props.dwellSeconds(), props.rearmSeconds());
    this.entryTracker = new ApproachTracker(props.dwellSeconds(), props.rearmSeconds());
    if (!props.enabled()) {
      log.info("nightingale.approach.enabled is false, approach alerts are off");
    }
  }

  @Scheduled(initialDelay = 2, fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
  void tick() {
    if (!props.enabled()) {
      return;
    }
    try {
      scan(Instant.now());
    } catch (RuntimeException e) {
      log.error("approach scan failed", e);
    }
  }

  /**
   * 한 바퀴. 테스트가 시각을 넣어 부른다.
   *
   * @return 이번 바퀴에 만든 경보 수
   */
  int scan(Instant now) {
    int raised = 0;
    for (Map.Entry<String, Tracked> entry : livePositions.snapshot().entrySet()) {
      String tag = entry.getKey();
      Tracked tracked = entry.getValue();
      PositionUpdated p = tracked.last();
      if (p.targetKind() != TargetKind.PATIENT_TAG || p.x() == null || p.y() == null) {
        continue;
      }
      if (p.state() != PositionState.VALID && p.state() != PositionState.DEGRADED) {
        continue;
      }
      RestrictedGeometry geometry = geometryOf(tracked.wardCode(), now);
      if (geometry == null || geometry.isEmpty()) {
        continue;
      }
      Optional<RestrictedGeometry.Hit> hit = geometry.nearest(p.x(), p.y());
      boolean inside = hit.isPresent() && hit.get().inside();
      boolean within = hit.isPresent() && geometry.within(hit.get());
      ApproachTracker.Decision entered = entryTracker.update(tag, inside, now);
      ApproachTracker.Decision approached = approachTracker.update(tag, within, now);
      Kind kind = null;
      Instant start = now;
      if (entered == ApproachTracker.Decision.TRIGGER) {
        kind = Kind.ENTRY;
        start = entryTracker.episodeStart(tag).orElse(now);
      } else if (approached == ApproachTracker.Decision.TRIGGER && !inside) {
        kind = Kind.APPROACH;
        start = approachTracker.episodeStart(tag).orElse(now);
      }
      if (kind == null) {
        continue;
      }
      try {
        writer.raise(kind, tag, p, tracked.wardCode(), hit.get(), geometry.radiusM(), start);
        raised++;
      } catch (RuntimeException e) {
        log.error("approach alert failed kind={} tag={} zone={}", kind, tag, hit.get().zoneId(), e);
      }
    }
    return raised;
  }

  private RestrictedGeometry geometryOf(String wardCode, Instant now) {
    if (wardCode == null) {
      return null;
    }
    CachedLayout cached = layouts.get(wardCode);
    if (cached != null && now.isBefore(cached.loadedAt().plus(props.layoutCacheTtl()))) {
      return cached.geometry();
    }
    RestrictedGeometry geometry = null;
    try {
      geometry =
          RestrictedGeometry.of(
              layoutService.active(wardCode),
              new HashSet<>(props.restrictedZoneIds()),
              new HashSet<>(props.restrictedZoneKinds()));
      if (cached == null || cached.geometry() == null) {
        log.info(
            "approach watch ward={} layout={} radius={}m restricted zones={}",
            wardCode,
            geometry.configVersion(),
            geometry.radiusM(),
            geometry.isEmpty() ? 0 : "set");
      }
    } catch (BusinessException e) {
      if (cached == null) {
        log.info("approach watch skipped ward={} ({})", wardCode, e.getMessage());
      }
    } catch (RuntimeException e) {
      log.warn("approach layout load failed ward={}", wardCode, e);
      if (cached != null) {
        return cached.geometry(); // 옛 것으로 버틴다
      }
    }
    layouts.put(wardCode, new CachedLayout(geometry, now));
    return geometry;
  }
}
