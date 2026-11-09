package com.ssafy.nightingale.positioning;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.MonitoringStates.Entry;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 감시 공백 판단(POS-07). 1초마다 메모리에 명단이 있는 병동의 입원 환자 전부를 다시 판단해, 지난번과 달라진 환자만 {@link MonitoringStates} 를
 * 고치고 {@code monitoring.changed} 로 보낸다.
 *
 * <p>판단 규칙(환자 한 명):
 *
 * <ul>
 *   <li>메모리 위치({@link LivePositions})에 그 환자의 태그가 있고 unknown 이 아니면 감시 중. stale 은 아직 마지막 좌표를 보이므로 감시
 *       중이다
 *   <li>태그가 있는데 unknown(30초 미수신)이면 감시 안 됨·{@code position_unknown}
 *   <li>메모리 위치에 없으면(서버가 뜬 뒤 한 번도 오지 않음) DB 에 태그 연결을 물어, 연결이 있으면 {@code position_unknown}, 없으면
 *       {@code tag_unlinked}
 * </ul>
 *
 * <p>한 바퀴는 메모리만 읽는다. 명단은 {@link EmrPatientService#cachedRosters}(EMR 에 가지 않음), 위치는 메모리이고, DB 는 위치가
 * 없는 환자에게만 묻는다(위치가 오는 태그의 환자 연결은 {@link PatientLinkSync} 가 이미 맞춰 둔다). 그래도 태그를 안 단 환자는 매초 묻게 되고
 * {@code tagOf} 는 쿼리 2개(연결, 장치)라 "태그 안 단 환자 수 × 2 쿼리/초"다. 환자가 많아지면 위치 없는 환자들을 IN 쿼리 하나로 묻는 메서드가
 * 필요하다(patient 패키지는 다른 담당이라 그쪽과 정한다). 처음 보는 환자가 감시 중이면 알리지 않고(웹은 항목이 없으면 감시 중), 명단에서 빠진 환자(퇴원)는 알리지
 * 않고 지운다. 전동은 감시 안 됨인 환자만 새 병동에 한 번 더 보낸다.
 *
 * <p>메모리를 먼저 고치고 나서 보낸다. 스냅샷(API-04)은 seq 를 먼저 읽고 감시 상태를 나중에 읽으므로, 보낸 뒤에 고치면 그 사이에 만든 스냅샷이 올라간 seq
 * 와 바뀌기 전 상태를 같이 담고, 웹은 그 메시지를 이미 반영한 순번으로 보고 버린다. 보내기에 실패하면 미전송으로 표시해 두고 다음 바퀴에 지금 상태를 다시 보낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MonitoringMonitor {

  private final EmrPatientService emrPatientService;
  private final PatientLinkService patientLinkService;
  private final LivePositions livePositions;
  private final MonitoringStates states;
  private final RealtimePublisher realtimePublisher;

  /** 메모리는 고쳤지만 아직 보내지 못한 환자. {@link #check} 가 synchronized 라 그 안에서만 고친다 */
  private final Set<String> unsent = new HashSet<>();

  @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
  void checkNow() {
    try {
      check(Instant.now());
    } catch (RuntimeException e) {
      log.error("monitoring check failed", e);
    }
  }

  /**
   * {@code now} 기준으로 전부 다시 판단해 바뀐 환자만 보낸다.
   *
   * @return 보낸 메시지 수
   */
  public synchronized int check(Instant now) {
    int sent = 0;
    Set<String> admitted = new HashSet<>();
    for (Map.Entry<String, List<EmrPatient>> ward : emrPatientService.cachedRosters().entrySet()) {
      for (EmrPatient patient : ward.getValue()) {
        String emrPatientId = patient.emrPatientId();
        admitted.add(emrPatientId);
        Judgment target;
        try {
          target = judge(emrPatientId);
        } catch (RuntimeException e) {
          // DB 가 안 되면 그 환자는 지난 상태를 그대로 두고 다음 바퀴에 다시 본다
          log.error("monitoring judge failed patient={}", emrPatientId, e);
          continue;
        }
        if (apply(ward.getKey(), emrPatientId, target, now)) {
          sent++;
        }
      }
    }
    states.retainAll(admitted);
    unsent.retainAll(admitted);
    return sent;
  }

  private Judgment judge(String emrPatientId) {
    Optional<PositionUpdated> last = livePositions.lastOfPatient(emrPatientId);
    if (last.isPresent()) {
      return last.get().state() == PositionState.UNKNOWN
          ? Judgment.POSITION_UNKNOWN
          : Judgment.MONITORING;
    }
    return patientLinkService.tagOf(emrPatientId).isPresent()
        ? Judgment.POSITION_UNKNOWN
        : Judgment.TAG_UNLINKED;
  }

  /** 지난 상태와 다르면 메모리를 고치고 보낸다. 지난번에 못 보낸 환자면 지금 상태를 다시 보낸다. 보냈으면 true */
  private boolean apply(String wardCode, String emrPatientId, Judgment target, Instant now) {
    Optional<Entry> before = states.of(emrPatientId);
    if (before.isPresent() && before.get().sameAs(target.status, target.reason)) {
      Entry seen = before.get();
      if (!seen.wardCode().equals(wardCode)) {
        // 전동. 감시 중이면 조용히 병동만 옮기고(웹은 항목이 없으면 감시 중), 감시 안 됨이면 새 병동 화면이 알 수 있게 그 병동에 한 번 보낸다.
        // since 는 그대로(상태가 바뀐 게 아니다)
        seen = seen.inWard(wardCode);
        states.put(emrPatientId, seen);
        if (seen.status() == MonitoringStatus.NOT_MONITORING) {
          unsent.add(emrPatientId);
        }
      }
      return unsent.contains(emrPatientId) && deliver(emrPatientId, seen);
    }
    if (before.isEmpty() && target == Judgment.MONITORING) {
      states.put(emrPatientId, new Entry(wardCode, target.status, null, now));
      return false;
    }
    Entry entry = new Entry(wardCode, target.status, target.reason, now);
    states.put(emrPatientId, entry);
    unsent.add(emrPatientId);
    return deliver(emrPatientId, entry);
  }

  /** 메모리에 둔 상태를 보낸다. 보냈으면 미전송 표시를 지우고 true, 실패하면 표시를 남겨 다음 바퀴에 다시 보낸다 */
  private boolean deliver(String emrPatientId, Entry entry) {
    if (!publish(entry.wardCode(), entry.toChanged(emrPatientId))) {
      return false;
    }
    unsent.remove(emrPatientId);
    return true;
  }

  /** 보냈으면 true. 실패하면 로그만 남긴다 */
  private boolean publish(String wardCode, MonitoringChanged changed) {
    try {
      realtimePublisher.broadcast(wardCode, MessageTypes.MONITORING_CHANGED, changed);
      return true;
    } catch (RuntimeException e) {
      log.error(
          "monitoring.changed publish failed patient={} ward={}",
          changed.emrPatientId(),
          wardCode,
          e);
      return false;
    }
  }

  private enum Judgment {
    MONITORING(MonitoringStatus.MONITORING, null),
    POSITION_UNKNOWN(MonitoringStatus.NOT_MONITORING, MonitoringReason.POSITION_UNKNOWN),
    TAG_UNLINKED(MonitoringStatus.NOT_MONITORING, MonitoringReason.TAG_UNLINKED);

    final MonitoringStatus status;
    final MonitoringReason reason;

    Judgment(MonitoringStatus status, MonitoringReason reason) {
      this.status = status;
      this.reason = reason;
    }
  }
}
