package com.ssafy.nightingale.positioning;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 환자별 마지막 감시 상태(메모리). {@link MonitoringMonitor} 가 1초마다 다시 판단해 바뀐 것만 고치고, 스냅샷(API-04)·환자 한
 * 명(API-07)이 읽는다. 서버가 재시작하면 비어 있고, 다음 판단에서 다시 채워진다.
 *
 * <p>항목이 없는 환자는 아직 판단 전이거나 명단에 없는 환자다. 웹은 항목이 없으면 감시 중으로 본다.
 */
@Component
public class MonitoringStates {

  /**
   * 환자 한 명의 감시 상태.
   *
   * @param wardCode 환자가 입원한 병동 코드(EMR 명단 기준). 보낼 통로
   * @param since 이 상태가 시작된 시각
   */
  public record Entry(
      String wardCode, MonitoringStatus status, MonitoringReason reason, Instant since) {

    boolean sameAs(MonitoringStatus status, MonitoringReason reason) {
      return this.status == status && this.reason == reason;
    }

    Entry inWard(String wardCode) {
      return new Entry(wardCode, status, reason, since);
    }

    public MonitoringChanged toChanged(String emrPatientId) {
      return new MonitoringChanged(emrPatientId, status, reason, since);
    }
  }

  private final Map<String, Entry> byPatient = new ConcurrentHashMap<>();

  /** 환자의 감시 상태. 판단 전이면 빈 값 */
  public Optional<Entry> of(String emrPatientId) {
    return Optional.ofNullable(byPatient.get(emrPatientId));
  }

  /** 병동 환자들의 감시 상태. 환자 ID 순. 스냅샷(API-04)의 {@code monitoring} 에 쓴다 */
  public List<MonitoringChanged> byWard(String wardCode) {
    return byPatient.entrySet().stream()
        .filter(e -> e.getValue().wardCode().equals(wardCode))
        .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
        .map(e -> e.getValue().toChanged(e.getKey()))
        .toList();
  }

  void put(String emrPatientId, Entry entry) {
    byPatient.put(emrPatientId, entry);
  }

  /** 명단에 없는 환자(퇴원·전동)의 상태를 지운다 */
  void retainAll(Set<String> emrPatientIds) {
    byPatient.keySet().retainAll(emrPatientIds);
  }

  /** 전부 비운다. 테스트용 */
  public void clear() {
    byPatient.clear();
  }
}
