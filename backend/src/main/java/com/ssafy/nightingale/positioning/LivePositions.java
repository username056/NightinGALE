package com.ssafy.nightingale.positioning;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Component;

/**
 * 태그별 마지막 위치(메모리). 받은 위치를 DB 에 쌓지 않고 여기에만 둔다. 스냅샷(API-04)·환자 카드(API-06)·감시 공백 판단이 읽고, 수신({@link
 * PositionIngestService})과 stale·unknown 판단({@link PositionStateMonitor})이 고친다.
 *
 * <p>서버가 재시작하면 비어 있고, 다음 위치가 올 때까지 그 태그는 없는 것으로 본다. 같은 태그의 갱신은 {@link #compute} 로만 해서 수신 스레드와 감시
 * 스레드가 겹쳐도 한 번에 하나씩 바뀐다.
 */
@Component
public class LivePositions {

  /**
   * 태그 하나의 추적 상태.
   *
   * @param last 마지막으로 알게 된 위치(대시보드에 보낸 것과 같은 모양). 감시가 stale·unknown 으로 바꾼 뒤에는 바꾼 값
   * @param receivedAt 마지막 위치를 서버가 받은 시각. stale·unknown 판단의 기준
   * @param lastBroadcastAt 이 태그를 마지막으로 {@code position.updated} 로 보낸 시각. 전송 간격 제한에 쓴다
   * @param wardCode 태그 장치의 병동 코드. 보낼 통로
   */
  public record Tracked(
      PositionUpdated last, Instant receivedAt, Instant lastBroadcastAt, String wardCode) {}

  private final Map<String, Tracked> byTag = new ConcurrentHashMap<>();

  /** 태그의 추적 상태. 서버가 뜬 뒤 받은 적이 없으면 빈 값 */
  public Optional<Tracked> find(String tagCode) {
    return Optional.ofNullable(byTag.get(tagCode));
  }

  /** 태그의 마지막 위치. 소영 초안·환자 카드가 쓴다 */
  public Optional<PositionUpdated> lastOf(String tagCode) {
    return find(tagCode).map(Tracked::last);
  }

  /** 환자가 단 태그의 마지막 위치. 같은 환자가 여러 태그에 잡혀 있으면 가장 최근에 받은 것 */
  public Optional<PositionUpdated> lastOfPatient(String emrPatientId) {
    if (emrPatientId == null) {
      return Optional.empty();
    }
    return byTag.values().stream()
        .filter(t -> emrPatientId.equals(t.last().emrPatientId()))
        .max(Comparator.comparing(Tracked::receivedAt))
        .map(Tracked::last);
  }

  /** 병동 태그들의 마지막 위치. 태그 ID 순. 스냅샷(API-04)의 {@code positions} 에 쓴다 */
  public List<PositionUpdated> byWard(String wardCode) {
    return byTag.values().stream()
        .filter(t -> t.wardCode().equals(wardCode))
        .map(Tracked::last)
        .sorted(Comparator.comparing(PositionUpdated::targetId))
        .toList();
  }

  /** 지금 추적 중인 전부의 복사본. 감시가 한 바퀴 돌 때 쓴다 */
  public Map<String, Tracked> snapshot() {
    return Map.copyOf(byTag);
  }

  /**
   * 태그의 추적 상태를 원자적으로 바꾼다. {@code updater} 는 지금 값(없으면 null)을 받아 새 값을 돌려준다. 같은 값을 돌려주면 바뀌지 않은 것이다.
   *
   * @return 바꾼 뒤의 값
   */
  public Tracked compute(String tagCode, UnaryOperator<Tracked> updater) {
    return byTag.compute(tagCode, (code, before) -> updater.apply(before));
  }

  /** 전부 비운다. 테스트용 */
  public void clear() {
    byTag.clear();
  }
}
