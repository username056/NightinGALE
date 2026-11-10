package com.ssafy.nightingale.pattern.service;

import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 환자·항목별 마지막 판정(메모리). {@link PatternService} 가 판정을 받을 때마다 같은 환자·항목의 이전 판정을 덮어쓰고, 스냅샷(API-04)이 읽는다.
 * 서버가 재시작하면 비어 있다.
 *
 * <p>나중에 받은 판정이 이긴다. 판정 모듈은 날짜 순서대로 보내고, 웹도 {@code pattern.detected} 를 받은 순서대로 덮어쓰므로 서버와 웹이 같은 값을
 * 갖는다. 회복(recovered)은 서버가 받은 날(Asia/Seoul)만 싣는다. 새벽 판정은 전날 데이터라 판정 대상 날짜({@code judgedFor})로 거르면
 * 받자마자 빠지기 때문에 받은 날로 거른다.
 */
@Component
public class PatternStates {

  /** 회복을 "그날" 로 셀 때 쓰는 시간대 */
  public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Seoul");

  private static final Comparator<PatternFinding> ORDER =
      Comparator.comparing(PatternFinding::emrPatientId).thenComparing(PatternFinding::item);

  private record Key(String emrPatientId, PatternItem item) {}

  /**
   * @param wardCode 받을 때 환자가 입원한 병동(EMR 명단 기준)
   * @param receivedOn 서버가 받은 날(Asia/Seoul)
   */
  private record Entry(String wardCode, PatternFinding finding, LocalDate receivedOn) {}

  private final Map<Key, Entry> latest = new ConcurrentHashMap<>();

  /** 병동 환자들의 판정. 환자 ID·항목 순이고, 회복은 오늘 받은 것만 */
  public List<PatternFinding> byWard(String wardCode) {
    return byWard(wardCode, LocalDate.now(HOSPITAL_ZONE));
  }

  /** {@link #byWard(String)} 와 같고 오늘 날짜를 직접 준다. 테스트용 */
  public List<PatternFinding> byWard(String wardCode, LocalDate today) {
    return latest.values().stream()
        .filter(e -> e.wardCode().equals(wardCode))
        .filter(e -> e.finding().level() != PatternLevel.RECOVERED || today.equals(e.receivedOn()))
        .map(Entry::finding)
        .sorted(ORDER)
        .toList();
  }

  void put(String wardCode, PatternFinding finding, LocalDate receivedOn) {
    latest.put(
        new Key(finding.emrPatientId(), finding.item()), new Entry(wardCode, finding, receivedOn));
  }

  /** 전부 비운다. 테스트용 */
  public void clear() {
    latest.clear();
  }
}
