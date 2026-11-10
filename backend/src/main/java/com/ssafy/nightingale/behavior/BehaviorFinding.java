package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.service.PatternSummary;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 하루 판정 결과({@code behavior_finding} 한 행, 설계 3.3). 같은 환자·항목은 하루 1건.
 *
 * @param id 저장 전이면 null
 * @param emrPatientId 환자
 * @param deviceId 그날 집계에 쓴 태그
 * @param day 판정한 날
 * @param item 항목
 * @param level 수준
 * @param baselineMean 직전 14일(ok 인 날) 평균
 * @param baselineSd 직전 14일 표준편차(하한 적용)
 * @param baselineDays 기준선에 쓴 날 수
 * @param currentValue 당일 대표값(보행 속도 m/s, 활동 범위는 하루 이동 거리 m)
 * @param unit 대표값 단위
 * @param cum7 최근 7일 누적 변화(첫날 − 당일). 보행 속도만
 * @param startedOn 변화가 시작된 날
 * @param days 시작일부터 며칠째
 * @param quality 당일 집계 품질
 * @param rules 걸린 규칙(R1~R4, 활동 범위는 어느 값인지 붙임)
 * @param evidence 판정 근거(최근 값·기준선·누적합). 환자 화면·카드용
 */
public record BehaviorFinding(
    UUID id,
    String emrPatientId,
    UUID deviceId,
    LocalDate day,
    FindingItem item,
    FindingLevel level,
    Double baselineMean,
    Double baselineSd,
    Integer baselineDays,
    double currentValue,
    String unit,
    Double cum7,
    LocalDate startedOn,
    int days,
    MobilityQuality quality,
    List<String> rules,
    Map<String, Object> evidence) {

  public BehaviorFinding {
    rules = rules == null ? List.of() : List.copyOf(rules);
    // Map.copyOf 는 null 값을 거부한다(cum7 없음 등). 순서 유지 읽기 전용 복사본
    evidence =
        evidence == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(evidence));
  }

  /** 아직 닫히지 않은 변화(주의·변화)인지. 다음 날 판정이 이 변화를 이어 간다 */
  public boolean open() {
    return level != FindingLevel.RECOVERED;
  }

  public BehaviorFinding withId(UUID newId) {
    return new BehaviorFinding(
        newId,
        emrPatientId,
        deviceId,
        day,
        item,
        level,
        baselineMean,
        baselineSd,
        baselineDays,
        currentValue,
        unit,
        cum7,
        startedOn,
        days,
        quality,
        rules,
        evidence);
  }

  /**
   * 카드용 한 줄. 표시 모듈({@code pattern.PatternSummary})과 같은 문장. 예) "보행 속도 0.92 → 0.71 m/s, 3일째", "보행 속도
   * 회복"
   */
  public String summary() {
    return PatternSummary.of(
        item.label(), PatternLevel.valueOf(level.name()), baselineMean, currentValue, unit, days);
  }
}
