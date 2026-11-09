package com.ssafy.nightingale.emr.service;

import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * EMR 병동 직원 명단(MEMR-08). 환자 명단({@link EmrPatientService})처럼 마지막으로 읽은 명단을 메모리에 두고, 스냅샷(API-04)은 EMR
 * 을 부르지 않고 그 값을 쓴다. 다시 읽기는 {@link EmrRosterRefresher} 가 환자 명단과 같은 간격으로 한다.
 *
 * <p>EMR 이 죽어 있어도 요청마다 timeout(3초)을 기다리지 않게 한다.
 *
 * <ul>
 *   <li>읽은 적 있는 병동: 메모리 값을 바로 준다. 다시 읽기에 실패하면 마지막 값을 그대로 둔다
 *   <li>처음 묻는 병동: 그 자리에서 한 번 읽는다. 실패하면 빈 목록을 주고, 그 뒤 요청은 EMR 을 부르지 않고 빈 목록. 다시 읽기가 살아나면 채운다
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmrStaffService {

  private final EmrStaffClient emrStaffClient;

  /** 병동 코드 → 마지막으로 읽은 직원 명단 */
  private final Map<String, List<EmrStaff>> byWard = new ConcurrentHashMap<>();

  /** 한 번이라도 물어본 병동. 다시 읽기 대상 */
  private final Set<String> requested = ConcurrentHashMap.newKeySet();

  /** 병동 직원. 직원 ID 순. 위 규칙대로 EMR 을 부르지 않거나 한 번만 부른다 */
  public List<EmrStaff> listByWard(String wardId) {
    List<EmrStaff> cached = byWard.get(wardId);
    if (cached != null) {
      return cached;
    }
    if (!requested.add(wardId)) {
      // 처음 읽기에 실패한 병동. 다시 읽기는 refresher 가 한다
      return List.of();
    }
    return load(wardId).orElse(List.of());
  }

  /** 물어본 적 있는 병동을 모두 다시 읽는다. 실패한 병동은 마지막 값을 그대로 둔다 */
  public void refreshAll() {
    requested.forEach(this::load);
  }

  private Optional<List<EmrStaff>> load(String wardId) {
    try {
      List<EmrStaff> staff = List.copyOf(emrStaffClient.listByWard(wardId));
      byWard.put(wardId, staff);
      return Optional.of(staff);
    } catch (EmrUnavailableException e) {
      log.warn("EMR staff list unavailable ward={}, keeping last list", wardId);
      return Optional.empty();
    }
  }
}
