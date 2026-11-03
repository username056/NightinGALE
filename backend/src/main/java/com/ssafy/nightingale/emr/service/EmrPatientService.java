package com.ssafy.nightingale.emr.service;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.dto.EmrRoster;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * EMR 환자 명단(EMR-02). 병동별 명단을 EMR 에서 읽어 메모리에만 두고, 다른 도메인(환자 카드, 차팅의 이름·침상 찾기, 경보)은 여기서 읽는다. DB 에는
 * 저장하지 않는다(환자 원본은 EMR, backend/README 'DB' 규칙).
 *
 * <p>명단은 처음 요청될 때 읽고, 그 뒤는 {@link #refresh} 가 바꿀 때까지 그대로 쓴다(30초마다 다시 읽기는 EMR-03). 다시 읽기에 실패하면 마지막
 * 명단을 {@code stale} 로 표시해 계속 쓴다. 한 번도 읽지 못한 병동은 버틸 명단이 없으므로 {@link EmrUnavailableException}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmrPatientService {

  private final EmrPatientClient emrPatientClient;

  /** 병동 코드 → 마지막으로 읽은 명단. 바뀔 때 통째로 교체해 읽는 쪽은 잠그지 않는다. */
  private final Map<String, EmrRoster> rosters = new ConcurrentHashMap<>();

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
    return cached != null ? cached : refresh(wardId, Instant.now());
  }

  /** 환자 한 명. 차팅이 초안에 환자 정보를 넣을 때(CHT-04) 쓴다. 찾는 순서는 {@link #lookup}. */
  public Optional<EmrPatient> find(String emrPatientId) {
    return lookup(emrPatientId).map(EmrPatientLookup::patient);
  }

  /**
   * 환자 한 명과 그 정보의 신선도. 캐시된 명단에 있으면 그 명단의 상태를, EMR 에 직접 물었으면 지금 시각을 붙인다.
   *
   * <p>캐시에 없으면 EMR 에 직접 묻고, 입원 중인 환자면 응답의 {@code wardId} 명단에 넣어 다음부터는 캐시에서 찾는다. 그 병동을 아직 읽은 적이 없으면
   * 한 명만 넣어 반쪽 명단을 만들지 않고 병동 전체를 읽는다. 퇴원 환자는 입원 명단에 속하지 않으므로 캐시하지 않는다.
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
      EmrRoster roster = rosters.get(patient.wardId());
      if (roster != null) {
        rosters.put(patient.wardId(), roster.with(patient));
      } else {
        try {
          refresh(patient.wardId(), now);
        } catch (EmrUnavailableException e) {
          // 방금 한 명은 받았으니 그 값으로 답하고, 명단은 다음 요청 때 다시 읽는다
        }
        cached = findCached(emrPatientId);
        if (cached.isPresent()) {
          return cached;
        }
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

  /**
   * EMR 에서 병동 명단을 다시 읽어 캐시를 바꾼다. 실패하면 마지막 명단을 stale 로 표시하고 그걸 돌려준다.
   *
   * @param now 읽은 시각으로 적을 값
   * @return 새 명단, 실패했으면 stale 표시한 마지막 명단
   * @throws EmrUnavailableException 실패했고 마지막 명단도 없을 때
   */
  public EmrRoster refresh(String wardId, Instant now) {
    try {
      EmrRoster fresh = new EmrRoster(wardId, emrPatientClient.listAdmitted(wardId), now, false);
      rosters.put(wardId, fresh);
      return fresh;
    } catch (EmrUnavailableException e) {
      EmrRoster last = rosters.get(wardId);
      if (last == null) {
        throw e;
      }
      EmrRoster stale = last.markStale();
      rosters.put(wardId, stale);
      log.warn(
          "EMR roster refresh failed ward={}, keeping roster fetched at {}",
          wardId,
          last.fetchedAt());
      return stale;
    }
  }
}
