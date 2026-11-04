package com.ssafy.nightingale.positioning;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 계산된 위치 한 건을 받아 처리하는 입구(POS-02). MQTT 구독({@link MqttPositionSubscriber})과 재생 API-09 가 부른다.
 *
 * <p>순서: 모양 확인 → 환자 태그만 → 태그의 장치·병동·환자 찾기 → 메모리 갱신 → 장치 수신 기록 → {@code position.updated}. 버리는 것은
 * 간호사 폰, 모르는 태그, 병동 없는 태그, 같은 출처에서 이미 받은 것보다 오래된 측정이다. 전송은 같은 태그에 마지막 전송 뒤 {@code
 * min-broadcast-interval}(500ms) 안이면 메모리만 갱신하고 건너뛰되, 상태나 구역이 바뀌면 바로 보낸다.
 *
 * <p>수신 스레드가 하나라 위치마다 DB 를 물으면 DB 가 느릴 때 뒤가 밀린다. 그래서 태그 → (장치, 병동, 환자)는 {@code lookup-cache-ttl} 동안
 * 메모리에 두고, 환자 연결은 {@link PatientLinkSync} 가 1초마다 추적 중인 태그 전부를 쿼리 하나로 다시 읽어 바뀐 것만 고친다({@link
 * #syncPatientLinks}). 장치 수신 기록({@code touch})도 5초에 한 번만 DB 에 쓴다. 정상 상태에서는 위치가 와도 DB 를 거의 건드리지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PositionIngestService {

  /** 장치 수신 시각을 다시 쓰기까지의 최소 간격. {@code DeviceService.TOUCH_INTERVAL}(DB 조건)과 같다 */
  static final Duration TOUCH_INTERVAL = Duration.ofSeconds(5);

  private final DeviceService deviceService;
  private final WardService wardService;
  private final PatientLinkService patientLinkService;
  private final LivePositions livePositions;
  private final RealtimePublisher realtimePublisher;
  private final NightingaleProperties props;

  /** 태그 코드 → DB 에서 찾아 둔 장치·병동·환자. 만료는 {@code lookup-cache-ttl}, 연결이 바뀌면 바로 삭제 */
  private final Map<String, Resolved> lookups = new ConcurrentHashMap<>();

  /** 태그 코드 → 마지막으로 장치 수신 시각을 DB 에 쓴 시각 */
  private final Map<String, Instant> touched = new ConcurrentHashMap<>();

  /** 한 번 경고한 대상. 모르는 태그가 초당 5번씩 와도 경고는 한 번만 남기고 나머지는 debug */
  private final Set<String> warned = ConcurrentHashMap.newKeySet();

  /**
   * 여러 건을 받은 순서대로 처리한다. 하나가 잘못됐거나(모양) 처리 중 오류가 나도(DB 등) 나머지는 처리한다. 오류가 난 건은 {@link
   * IngestOutcome#FAILED} 로 표시하고 로그만 남긴다.
   */
  public List<IngestOutcome> acceptAll(
      List<PositionReport> reports, Instant receivedAt, boolean replay) {
    return reports.stream().map(report -> acceptQuietly(report, receivedAt, replay)).toList();
  }

  private IngestOutcome acceptQuietly(PositionReport report, Instant receivedAt, boolean replay) {
    try {
      return accept(report, receivedAt, replay);
    } catch (RuntimeException e) {
      log.error("position ingest failed target={}", report == null ? null : report.targetId(), e);
      return IngestOutcome.FAILED;
    }
  }

  /**
   * 위치 한 건을 처리한다.
   *
   * @param receivedAt 서버가 받은 시각. stale·unknown 판단과 전송 간격의 기준
   * @param replay 재생 도구가 넣은 위치면 true. 대시보드가 '재생' 배지를 붙인다
   */
  public IngestOutcome accept(PositionReport report, Instant receivedAt, boolean replay) {
    if (report == null || !report.isWellFormed()) {
      warnOnce(
          "malformed:" + (report == null ? "null" : report.targetId()),
          "위치 메시지 모양이 맞지 않음 {}",
          report);
      return IngestOutcome.DROPPED_MALFORMED;
    }
    String tagCode = report.targetId();
    if (report.targetKind() != TargetKind.PATIENT_TAG) {
      log.debug("위치 버림(환자 태그 아님) target={} kind={}", tagCode, report.targetKind());
      return IngestOutcome.DROPPED_NOT_PATIENT_TAG;
    }
    Resolved resolved = resolve(tagCode, receivedAt);
    if (resolved == null) {
      warnOnce("device:" + tagCode, "위치 버림(장치 테이블에 없는 환자 태그) target={}", tagCode);
      return IngestOutcome.DROPPED_UNKNOWN_DEVICE;
    }
    if (resolved.wardCode() == null) {
      warnOnce("ward:" + tagCode, "위치 버림(태그 장치에 병동 없음) target={}", tagCode);
      return IngestOutcome.DROPPED_NO_WARD;
    }
    PositionUpdated updated = report.toPositionUpdated(resolved.emrPatientId(), replay);

    Decision decision = new Decision();
    livePositions.compute(
        tagCode,
        before -> {
          if (before != null && isOutOfOrder(before.last(), updated)) {
            decision.outcome = IngestOutcome.DROPPED_OUT_OF_ORDER;
            return before;
          }
          boolean send = before == null || shouldSendNow(before, updated, receivedAt);
          decision.outcome = send ? IngestOutcome.PUBLISHED : IngestOutcome.STORED;
          return new Tracked(
              updated,
              receivedAt,
              send ? receivedAt : before.lastBroadcastAt(),
              resolved.wardCode());
        });
    if (decision.outcome == IngestOutcome.DROPPED_OUT_OF_ORDER) {
      log.debug("위치 버림(이미 받은 것보다 오래됨) target={} measuredAt={}", tagCode, updated.measuredAt());
      return decision.outcome;
    }

    touch(resolved, receivedAt);
    if (decision.outcome == IngestOutcome.PUBLISHED) {
      broadcast(resolved.wardCode(), updated);
    }
    return decision.outcome;
  }

  /**
   * 추적 중인 태그들의 환자 연결을 DB 에서 한 번에 읽어(IN 쿼리 1개) 바뀐 태그만 고친다. {@link PatientLinkSync} 가 1초마다 부른다. 해제된
   * 환자가 조용한 태그의 옛 위치로 계속 보이거나, 새로 연결한 환자가 다음 위치가 올 때까지 위치 없이 보이지 않게 하고, 조회 캐시의 환자도 같이 맞춘다. 연결·해제
   * 코드(명헌)를 건드리지 않는 대신 반영이 최대 1초 늦는다.
   *
   * @return 환자가 바뀐 태그 수
   */
  public int syncPatientLinks(Instant now) {
    Map<String, Tracked> tracked = livePositions.snapshot();
    if (tracked.isEmpty()) {
      return 0;
    }
    Map<UUID, String> tagByDevice = new HashMap<>();
    for (String tagCode : tracked.keySet()) {
      Resolved resolved = resolve(tagCode, now);
      if (resolved != null) {
        tagByDevice.put(resolved.deviceId(), tagCode);
      }
    }
    Map<UUID, String> current = patientLinkService.currentPatients(tagByDevice.keySet());
    int changed = 0;
    for (Map.Entry<UUID, String> entry : tagByDevice.entrySet()) {
      String emrPatientId = current.get(entry.getKey());
      lookups.computeIfPresent(entry.getValue(), (code, old) -> old.withPatient(emrPatientId));
      if (relink(entry.getValue(), emrPatientId, now)) {
        changed++;
      }
    }
    return changed;
  }

  /**
   * 메모리에 있는 태그의 마지막 위치에 붙은 환자를 바꾸고 {@code position.updated} 로 한 번 보낸다.
   *
   * @return 실제로 바뀌었으면 true. 위치가 없던 태그거나 이미 같은 환자면 false
   */
  boolean relink(String tagCode, String emrPatientId, Instant now) {
    Decision decision = new Decision();
    Tracked after =
        livePositions.compute(
            tagCode,
            before -> {
              if (before == null || Objects.equals(before.last().emrPatientId(), emrPatientId)) {
                return before;
              }
              decision.outcome = IngestOutcome.PUBLISHED;
              return new Tracked(
                  withPatient(before.last(), emrPatientId),
                  before.receivedAt(),
                  now,
                  before.wardCode());
            });
    if (decision.outcome != IngestOutcome.PUBLISHED) {
      return false;
    }
    broadcast(after.wardCode(), after.last());
    return true;
  }

  /** 캐시에 있으면 그것, 없거나 만료됐으면 DB 에서 찾아 넣는다. 장치 테이블에 없는 태그면 null(캐시하지 않음) */
  private Resolved resolve(String tagCode, Instant now) {
    Resolved cached = lookups.get(tagCode);
    if (cached != null && now.isBefore(cached.expiresAt())) {
      return cached;
    }
    Optional<Device> found = deviceService.findByCode(tagCode);
    if (found.isEmpty() || !found.get().isPatientTag()) {
      lookups.remove(tagCode);
      return null;
    }
    Device device = found.get();
    String wardCode = wardService.codeOf(device.getWardId()).orElse(null);
    String emrPatientId =
        patientLinkService.currentPatients(List.of(device.getId())).get(device.getId());
    Resolved resolved =
        new Resolved(
            device.getId(), wardCode, emrPatientId, now.plus(props.positioning().lookupCacheTtl()));
    lookups.put(tagCode, resolved);
    return resolved;
  }

  /**
   * 같은 출처(실제 ↔ 실제, 재생 ↔ 재생)에서 측정 시각이 같거나 오래된 것만 순서 뒤바뀜으로 본다. 재생 데이터의 시각은 실제 시계와 무관하므로(시뮬레이터 정답 파일의
   * 상대 시각 등) 출처가 바뀌면 시각을 비교하지 않고 받는다. 아니면 재생을 한 번 돌린 뒤 실제 위치가 영영 버려질 수 있다
   */
  private static boolean isOutOfOrder(PositionUpdated last, PositionUpdated now) {
    return last.replay() == now.replay() && !now.measuredAt().isAfter(last.measuredAt());
  }

  /** 상태·구역이 바뀌었으면 바로, 아니면 마지막 전송 뒤 최소 간격이 지났을 때만 */
  private boolean shouldSendNow(Tracked before, PositionUpdated now, Instant receivedAt) {
    PositionUpdated last = before.last();
    if (last.state() != now.state() || !Objects.equals(last.zoneId(), now.zoneId())) {
      return true;
    }
    Duration minInterval = props.positioning().minBroadcastInterval();
    return before.lastBroadcastAt() == null
        || !receivedAt.isBefore(before.lastBroadcastAt().plus(minInterval));
  }

  /**
   * 위치가 왔다는 것은 태그가 살아 있다는 뜻이라 장치 수신 시각을 기록한다(센서 연결 상태 패널). DB 는 {@link #TOUCH_INTERVAL} 에 한 번만 쓰고,
   * 실패해도 위치 처리는 계속한다
   */
  private void touch(Resolved resolved, Instant receivedAt) {
    Instant last = touched.get(resolved.tagCodeKey());
    if (last != null && receivedAt.isBefore(last.plus(TOUCH_INTERVAL))) {
      return;
    }
    try {
      deviceService.touch(resolved.deviceId(), receivedAt, null);
      touched.put(resolved.tagCodeKey(), receivedAt);
    } catch (RuntimeException e) {
      log.warn("device touch failed device={}", resolved.deviceId(), e);
    }
  }

  private void broadcast(String wardCode, PositionUpdated updated) {
    try {
      realtimePublisher.broadcast(wardCode, MessageTypes.POSITION_UPDATED, updated);
    } catch (RuntimeException e) {
      log.error("position publish failed target={} ward={}", updated.targetId(), wardCode, e);
    }
  }

  private static PositionUpdated withPatient(PositionUpdated last, String emrPatientId) {
    return new PositionUpdated(
        last.targetId(),
        last.targetKind(),
        emrPatientId,
        last.x(),
        last.y(),
        last.zoneId(),
        last.state(),
        last.measuredAt(),
        last.replay());
  }

  private void warnOnce(String key, String message, Object arg) {
    if (warned.add(key)) {
      log.warn(message + " (같은 대상은 다시 경고하지 않음)", arg);
    } else {
      log.debug(message, arg);
    }
  }

  /** 태그 하나를 DB 에서 찾아 둔 결과. 병동이 없으면 wardCode null, 연결된 환자가 없으면 emrPatientId null */
  private record Resolved(UUID deviceId, String wardCode, String emrPatientId, Instant expiresAt) {

    Resolved withPatient(String newPatientId) {
      return new Resolved(deviceId, wardCode, newPatientId, expiresAt);
    }

    /** touch 기록의 키. 장치 ID 문자열 */
    String tagCodeKey() {
      return deviceId.toString();
    }
  }

  /** {@link LivePositions#compute} 안에서 정한 결과를 밖으로 꺼내는 그릇 */
  private static final class Decision {
    IngestOutcome outcome;
  }
}
