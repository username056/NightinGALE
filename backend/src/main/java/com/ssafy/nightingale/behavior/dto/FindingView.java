package com.ssafy.nightingale.behavior.dto;

import com.ssafy.nightingale.behavior.BehaviorFinding;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 판정 한 건(환자 화면·경보 상세용). 값 설명은 {@link BehaviorFinding} */
public record FindingView(
    UUID id,
    LocalDate day,
    String item,
    String label,
    String level,
    Double baselineMean,
    Double baselineSd,
    Integer baselineDays,
    double currentValue,
    String unit,
    Double cum7,
    LocalDate startedOn,
    int days,
    String quality,
    List<String> rules,
    Map<String, Object> evidence,
    String summary) {

  public static FindingView from(BehaviorFinding f) {
    return new FindingView(
        f.id(),
        f.day(),
        f.item().code(),
        f.item().label(),
        f.level().code(),
        f.baselineMean(),
        f.baselineSd(),
        f.baselineDays(),
        f.currentValue(),
        f.unit(),
        f.cum7(),
        f.startedOn(),
        f.days(),
        f.quality().code(),
        f.rules(),
        f.evidence(),
        f.summary());
  }
}
