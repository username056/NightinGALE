package com.ssafy.nightingale.behavior;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * {@link BaselineEvaluator} 가 낸 하루 판정(저장 전). 시작일·일수·경보는 {@link BehaviorDailyJob} 이 이전 판정을 보고 붙인다.
 *
 * @param changePoint CUSUM(R3)이 찾은 변화 시작일. 없으면 null(처음 걸린 날이 시작일)
 */
public record FindingDraft(
    FindingItem item,
    FindingLevel level,
    Double baselineMean,
    Double baselineSd,
    Integer baselineDays,
    double currentValue,
    Double cum7,
    List<String> rules,
    Map<String, Object> evidence,
    LocalDate changePoint) {}
