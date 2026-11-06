package com.ssafy.nightingale.emr.service;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.dto.EmrRefreshResult;
import com.ssafy.nightingale.emr.dto.EmrRoster;
import com.ssafy.nightingale.patient.dto.PatientChangedPayload;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * EMR 환자 명단(EMR-02·03). 병동별 명단을 EMR 에서 읽어 메모리에만 두고, 다른 도메인(환자 카드, 차팅의 이름·침상 찾기, 경보)은 여기서 읽는다. DB 에는
 * 저장하지 않는다(환자 원본은 EMR, backend/README 'DB' 규칙).
 *
 * <p>명단은 처음 요청될 때 읽고, 그 뒤는 {@link EmrRosterRefresher} 가 주기적으로 {@link #refreshAll} 을 불러 다시 읽는다. 다시
 * 읽어서 옛 명단과 다른 환자가 있으면 그 병동 실시간 통로로 {@code patient.changed}(reason {@value #REASON_EMR_SYNC})를 보내고,
 * 웹은 환자 목록을 다시 부른다. 다시 읽기에 실패하면 마지막 명단을 {@code stale} 로 표시해 계속 쓰고 알리지 않는다. 한 번도 읽지 못한 병동은 버틸 명단이
 * 없으므로 {@link EmrUnavailableException}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmrPatientService {

  /** {@code patient.changed} 의 reason. EMR 명단을 다시 읽어 바뀐 것을 알았을 때 */
  public static final String REASON_EMR_SYNC = "EMR_SYNC";

  private final EmrPatientClient emrPatientClient;
  private final RealtimePublisher realtimePublisher;

  /** 병동 코드 → 마지막으로 읽은 명단. 바뀔 때 통째로 교체해 읽는 쪽은 잠그지 않는다. */
  private final Map<String, EmrRoster> rosters = new ConcurrentHashMap<>();

  /** 병동별 쓰기 잠금. 스케줄러의 다시 읽기와 첫 요청의 읽기가 같은 병동에 겹칠 때 옛 명단과의 비교가 꼬이지 않게 한다 */
  private final Map<String, Object> locks = new ConcurrentHashMap<>();

  /**
   * 병동의 입원 환자 명단(메모리 캐시). 차팅이 구술 속 이름·침상으로 환자를 찾을 때(CHT-02) 쓴다.
   *
   * @throws EmrUnavailableException 아직 읽은 적 없는 병동인데 EMR 이 응답하지 않을 때
   */
  public List<EmrPatient> listAdmitted(String wardId) {
    return roster(wardId).patients();
  }

  /**
   * 병동 명단과 그 상태(stale, 읽은 시각). 환자 카드 목록·스냅샷(API-06·04)이 {@code emrStale}·{@code emrFetchedAt} 을 붙일
   * 때 쓴다.
   */
  public EmrRoster roster(String wardId) {
    EmrRoster cached = rosters.get(wardId);
    return cached != null ? cached : refresh(wardId, Instant.now()).roster();
  }

  /**
   * 메모리에 명단이 있는 병동 전부(병동 코드 → 입원 환자). EMR 에는 가지 않으므로 1초마다 도는 감시 공백 판단(POS-07)이 쓴다. 아무도 조회한 적 없는 병동은
   * 볼 화면도 없으니 빠진다. 다시 읽기에 실패해 stale 인 명단도 그대로 준다.
   */
  public Map<String, List<EmrPatient>> cachedRosters() {
    Map<String, List<EmrPatient>> result = new LinkedHashMap<>();
    rosters.forEach((wardId, roster) -> result.put(wardId, roster.patients()));
    return Map.copyOf(result);
  }

  /** 환자 한 명. 차팅이 초안에 환자 정보를 넣을 때(CHT-04) 쓴다. 찾는 순서는 {@link #lookup}. */
  public Optional<EmrPatient> find(String emrPatientId) {
    return lookup(emrPatientId).map(EmrPatientLookup::patient);
  }

  /**
   * 환자 한 명과 그 정보의 신선도. 캐시된 명단에 있으면 그 명단의 상태를, EMR 에 직접 물었으면 지금 시각을 붙인다.
   *
   * <p>캐시에 없으면 EMR 에 직접 묻고, 입원 중인 환자면 응답의 {@code wardId} 명단에 넣어 다음부터는 캐시에서 찾는다. 그 병동을 아직 읽은 적이 없으면
   * 한 명만 넣어 반쪽 명단을 만들지 않고 병동 전체를 읽는다. 퇴원 환자는 입원 명단에 속하지 않으므로 캐시하지 않는다. 명단에 넣은 환자는 새로 알게 된 입원이라
   * {@code patient.changed} 로 알린다.
   *
   * @throws EmrUnavailableException 캐시에 없고 EMR 도 응답하지 않을 때. 없는 환자인지 알 수 없으므로 empty 로 답하지 않는다
   */
  public Optional<EmrPatientLookup> lookup(String emrPatientId) {
    Optional<EmrPatientLookup> cached = findCached(emrPatientId);
    if (cached.isPresent()) {
      return cached;
    }
    Optional<EmrPatient> found = emrPatientClient.find(emrPatientId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    EmrPatient patient = found.get();
    Instant now = Instant.now();
    if (patient.status() == EmrPatientStatus.ADMITTED && patient.wardId() != null) {
      if (!insert(patient)) {
        try {
          refresh(patient.wardId(), now);
        } catch (EmrUnavailableException e) {
          // 방금 한 명은 받았으니 그 값으로 답하고, 명단은 다음 요청 때 다시 읽는다
        }
      }
      cached = findCached(emrPatientId);
      if (cached.isPresent()) {
        return cached;
      }
    }
    return Optional.of(new EmrPatientLookup(patient, false, now));
  }

  private Optional<EmrPatientLookup> findCached(String emrPatientId) {
    for (EmrRoster roster : rosters.values()) {
      for (EmrPatient patient : roster.patients()) {
        if (patient.emrPatientId().equals(emrPatientId)) {
          return Optional.of(new EmrPatientLookup(patient, roster.stale(), roster.fetchedAt()));
        }
      }
    }
    return Optional.empty();
  }

  /** 이미 읽은 병동 명단에 환자 한 명을 넣고 알린다. 그 병동을 읽은 적이 없으면 넣지 않고 false. */
  private boolean insert(EmrPatient patient) {
    String wardId = patient.wardId();
    synchronized (lockOf(wardId)) {
      EmrRoster roster = rosters.get(wardId);
      if (roster == null) {
        return false;
      }
      rosters.put(wardId, roster.with(patient));
    }
    notifyChanged(wardId, List.of(patient.emrPatientId()));
    return true;
  }

  /**
   * EMR 에서 병동 명단을 다시 읽어 캐시를 바꾸고, 옛 명단과 비교해 바뀐 환자가 있으면 {@code patient.changed} 를 보낸다. 처음 읽는 병동은 비교할
   * 옛 명단이 없으니 보내지 않는다(웹은 스냅샷으로 받는다). 실패하면 마지막 명단을 stale 로 표시하고 보내지 않는다. 살아나면 마지막 성공 명단과 비교하므로 죽어 있던
   * 동안 바뀐 것은 그때 한 번에 알린다.
   *
   * @param now 읽은 시각으로 적을 값
   * @return 새 명단과 바뀐 환자 ID. 실패했으면 stale 표시한 마지막 명단과 빈 목록
   * @throws EmrUnavailableException 실패했고 마지막 명단도 없을 때
   */
  public EmrRefreshResult refresh(String wardId, Instant now) {
    EmrRefreshResult result;
    synchronized (lockOf(wardId)) {
      EmrRoster last = rosters.get(wardId);
      List<EmrPatient> fetched;
      try {
        fetched = emrPatientClient.listAdmitted(wardId);
      } catch (EmrUnavailableException e) {
        if (last == null) {
          throw e;
        }
        EmrRoster stale = last.markStale();
        rosters.put(wardId, stale);
        log.warn(
            "EMR roster refresh failed ward={}, keeping roster fetched at {}",
            wardId,
            last.fetchedAt());
        return new EmrRefreshResult(stale, List.of());
      }
      EmrRoster fresh = new EmrRoster(wardId, fetched, now, false);
      rosters.put(wardId, fresh);
      List<String> changed = last == null ? List.of() : changedIds(last, fresh);
      result = new EmrRefreshResult(fresh, changed);
    }
    notifyChanged(wardId, result.changedPatientIds());
    return result;
  }

  /**
   * 메모리에 있는 병동 전부를 다시 읽는다(EMR-03 주기 작업, API-11). 아무도 조회한 적 없는 병동은 알릴 화면도 없으므로 읽지 않는다.
   *
   * @return 병동별 결과. 캐시된 병동은 버틸 명단이 있어 실패해도 예외 대신 stale 결과가 들어간다
   */
  public List<EmrRefreshResult> refreshAll(Instant now) {
    List<EmrRefreshResult> results = new ArrayList<>();
    for (String wardId : List.copyOf(rosters.keySet())) {
      results.add(refresh(wardId, now));
    }
    return results;
  }

  /**
   * 옛 명단과 새 명단을 환자 ID 로 맞춰 바뀐 환자를 모은다. 새 명단에만 있으면 입원, 옛 명단에만 있으면 퇴원·전동, 양쪽에 있는데 값이 다르면 침상·낙상 고위험 같은
   * 변경이다. {@code updatedAt} 만 믿지 않고 값 전체를 비교한다(진짜 EMR 이 수정 시각을 꼭 올린다는 보장이 없다).
   */
  static List<String> changedIds(EmrRoster before, EmrRoster after) {
    Map<String, EmrPatient> old = new LinkedHashMap<>();
    for (EmrPatient p : before.patients()) {
      old.put(p.emrPatientId(), p);
    }
    List<String> changed = new ArrayList<>();
    for (EmrPatient p : after.patients()) {
      EmrPatient was = old.remove(p.emrPatientId());
      if (!p.equals(was)) {
        changed.add(p.emrPatientId());
      }
    }
    changed.addAll(old.keySet());
    return changed;
  }

  private void notifyChanged(String wardId, List<String> emrPatientIds) {
    if (emrPatientIds.isEmpty()) {
      return;
    }
    try {
      realtimePublisher.broadcast(
          wardId,
          MessageTypes.PATIENT_CHANGED,
          new PatientChangedPayload(emrPatientIds, REASON_EMR_SYNC));
    } catch (RuntimeException e) {
      log.error("patient.changed publish failed ward={} patients={}", wardId, emrPatientIds, e);
    }
  }

  private Object lockOf(String wardId) {
    return locks.computeIfAbsent(wardId, k -> new Object());
  }
}
