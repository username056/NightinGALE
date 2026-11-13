package com.ssafy.nightingale.route;

import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.route.RouteLayouts.NightWindow;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 위치 이력({@code position_log})을 주기적으로 읽어 이동을 만들고, 최근에 끝난 이동을 판정한다.
 *
 * <ul>
 *   <li>전용 스레드 하나로 돈다. 공용 {@code @Scheduled} 스레드는 위치 이력 저장·이탈 접근 감시(1초 주기)가 같이 쓰는데, GMS 응답을 기다리면(한
 *       이동에 최대 수십 초) 그 작업들이 밀린다
 *   <li>위치 수신({@code positioning})·위치 이력 저장({@code behavior})은 손대지 않고 DB 를 읽기만 한다
 *   <li>새 위치는 행 번호({@code position_log.id})로 찾는다. 측정 시각이 과거인 행을 나중에 넣어도(시연 데이터) 그 태그를 다시 읽는다
 *   <li>태그마다 "이 시각 앞은 다 읽었다"를 메모리에 둔다. 서버를 다시 켜면 마지막 이동이 끝난 시각부터(없으면 평소 기간의 처음부터) 다시 읽는다. 같은 이동은
 *       유니크 제약으로 한 번만 저장된다
 *   <li>끝난 지 {@code judgeLookback} 안의 이동만 판정한다. 그보다 오래된 이동은 평소 기록으로만 남는다. 과거 위치 이력을 한꺼번에 넣어도 GMS 를
 *       그만큼 부르지 않는다
 *   <li>{@code nightingale.route.enabled=false} 면 아무것도 하지 않는다
 * </ul>
 */
@Slf4j
@Component
public class RouteScanner implements DisposableBean {

  /** 움직인 점이 없는 태그는 이만큼 전까지 읽은 것으로 친다. 다음 바퀴에 읽는 양을 줄인다 */
  static final Duration IDLE_REWIND = Duration.ofMinutes(1);

  private final RouteRepository repository;
  private final RouteJudgmentService judgmentService;
  private final RouteLayouts layouts;
  private final PatientLinkService patientLinkService;
  private final RouteProperties props;
  private final TripSegmenter segmenter;

  /** 장치 ID → 이 시각 앞의 위치는 다 읽었다 */
  private final Map<UUID, Instant> cursors = new HashMap<>();

  /** 아직 걷는 중인 묶음이 있어 새 위치가 없어도 다음 바퀴에 다시 볼 태그 */
  private final Set<UUID> open = new HashSet<>();

  /** 여기까지의 위치 행은 봤다. 첫 바퀴 전이면 null */
  private Long lastSeenId;

  private ScheduledExecutorService executor;

  public RouteScanner(
      RouteRepository repository,
      RouteJudgmentService judgmentService,
      RouteLayouts layouts,
      PatientLinkService patientLinkService,
      RouteProperties props) {
    this.repository = repository;
    this.judgmentService = judgmentService;
    this.layouts = layouts;
    this.patientLinkService = patientLinkService;
    this.props = props;
    this.segmenter =
        new TripSegmenter(props.gapSplit(), props.minTripLengthM(), props.minTripPoints());
  }

  @EventListener(ApplicationReadyEvent.class)
  void start() {
    if (!props.enabled()) {
      log.info("nightingale.route.enabled is false, route judgment is off");
      return;
    }
    synchronized (this) {
      if (executor != null) {
        return;
      }
      executor =
          Executors.newSingleThreadScheduledExecutor(
              Thread.ofPlatform().name("route-scan").daemon().factory());
      long intervalMs = Math.max(1000, props.scanInterval().toMillis());
      executor.scheduleWithFixedDelay(this::tick, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
    }
  }

  @Override
  public void destroy() {
    synchronized (this) {
      if (executor != null) {
        executor.shutdownNow();
        executor = null;
      }
    }
  }

  private void tick() {
    try {
      scanOnce(Instant.now());
    } catch (RuntimeException e) {
      log.warn("route scan failed", e);
    }
  }

  /**
   * 한 바퀴: 새 위치가 있는 태그의 이동을 만들어 저장하고, 아직 판정하지 않은 최근 이동을 판정한다. 테스트가 시각을 넣어 직접 부른다.
   *
   * @return 이번 바퀴에 판정한 이동 수
   */
  public synchronized int scanOnce(Instant now) {
    if (!props.enabled()) {
      return 0;
    }
    long maxId = repository.maxPositionId();
    // 태그 → 새 위치 중 가장 이른 측정 시각(모르면 null)
    Map<UUID, Instant> todo = new LinkedHashMap<>();
    if (lastSeenId == null) {
      for (UUID deviceId :
          repository.activeDevices(now.minus(props.judgeLookback()), props.includeReplay())) {
        todo.put(deviceId, null);
      }
    } else if (maxId > lastSeenId) {
      todo.putAll(repository.newPositionsByDevice(lastSeenId, maxId, props.includeReplay()));
    }
    for (UUID deviceId : open) {
      todo.putIfAbsent(deviceId, null);
    }
    lastSeenId = maxId;

    for (Map.Entry<UUID, Instant> entry : todo.entrySet()) {
      try {
        buildTrips(entry.getKey(), now, entry.getValue());
      } catch (RuntimeException e) {
        log.warn("route trip build failed device={}", entry.getKey(), e);
      }
    }

    int judged = 0;
    for (Trip trip :
        repository.findUnjudged(now.minus(props.judgeLookback()), props.maxJudgmentsPerScan())) {
      try {
        judgmentService.judge(trip);
        judged++;
      } catch (RuntimeException e) {
        log.warn("route judgment failed trip={}", trip.id(), e);
      }
    }
    return judged;
  }

  /**
   * 한 태그의 아직 읽지 않은 위치에서 끝난 이동을 잘라 저장한다.
   *
   * @param earliestNew 이번에 새로 들어온 위치 중 가장 이른 측정 시각. 이미 읽은 구간보다 앞이면 거기서부터 다시 읽는다. 모르면 null
   * @return 새로 저장한 이동 수
   */
  int buildTrips(UUID deviceId, Instant now, Instant earliestNew) {
    Instant historyStart = now.minus(Duration.ofDays(props.historyDays()));
    Instant from = cursors.get(deviceId);
    if (from == null) {
      from =
          repository
              .latestEndedAt(deviceId)
              .map(ended -> ended.plusMillis(1))
              .filter(ended -> ended.isAfter(historyStart))
              .orElse(historyStart);
    }
    if (earliestNew != null && earliestNew.isBefore(from)) {
      from = earliestNew.isBefore(historyStart) ? historyStart : earliestNew;
    }
    List<TripPoint> points =
        repository.readMoving(deviceId, from, now, props.gapSplit(), props.includeReplay());
    if (points.isEmpty()) {
      // 움직인 점이 없다. 다음 바퀴에 같은 구간을 다시 읽지 않게 앞으로 당겨 둔다
      Instant idle = now.minus(IDLE_REWIND);
      cursors.put(deviceId, idle.isAfter(from) ? idle : from);
      open.remove(deviceId);
      return 0;
    }

    List<List<TripPoint>> runs = segmenter.runs(points);
    Instant settledBefore = now.minus(props.settle());
    List<TripPoint> tail = runs.get(runs.size() - 1);
    boolean tailOpen = tail.get(tail.size() - 1).at().isAfter(settledBefore);
    int finished = tailOpen ? runs.size() - 1 : runs.size();

    NightWindow night = layouts.nightWindow(deviceId);
    int stored = 0;
    for (int i = 0; i < finished; i++) {
      List<TripPoint> run = runs.get(i);
      if (!segmenter.isTrip(run)) {
        continue;
      }
      String patient = patientLinkService.patientAt(deviceId, run.get(0).at()).orElse(null);
      Trip trip =
          TripSegmenter.toTrip(
              deviceId, patient, run, props.cellSizeM(), props.zone(), night.start(), night.end());
      if (repository.insertTrip(trip).isPresent()) {
        stored++;
      }
    }
    if (tailOpen) {
      // 아직 걷는 중인 묶음은 다음 바퀴에 처음부터 다시 읽는다
      cursors.put(deviceId, tail.get(0).at());
      open.add(deviceId);
    } else {
      cursors.put(deviceId, tail.get(tail.size() - 1).at().plusMillis(1));
      open.remove(deviceId);
    }
    return stored;
  }
}
