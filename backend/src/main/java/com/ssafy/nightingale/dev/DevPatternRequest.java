package com.ssafy.nightingale.dev;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternQuality;
import com.ssafy.nightingale.pattern.service.PatternSummary;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 개발용 판정 입구에 넣는 판정 한 건. 필드 이름은 {@code pattern.detected} payload 와 같고, 아래 값은 빼도 된다.
 *
 * @param baseline 평소 값. 없으면 문구에 현재 값만 쓴다
 * @param quality 없으면 ok
 * @param judgedFor 판정 대상 날짜. 없으면 오늘(Asia/Seoul)
 * @param summary 카드 문구. 없으면 항목 기본 이름으로 만든다. 활동 반경에서 걸린 값 이름(총 이동 거리 등)을 보이려면 직접 준다
 * @param findingId 없으면 새로 만든다
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DevPatternRequest(
    @NotBlank String emrPatientId,
    @NotNull PatternItem item,
    @NotNull PatternLevel level,
    Double baseline,
    @NotNull Double current,
    @NotBlank String unit,
    @NotNull LocalDate startedOn,
    @NotNull @Min(1) Integer days,
    PatternQuality quality,
    LocalDate judgedFor,
    String summary,
    String findingId) {

  /** 빠진 값을 채워 판정으로 바꾼다. 개발용 입구로 넣은 판정은 늘 {@code replay=true} */
  PatternFinding toFinding(LocalDate today) {
    return new PatternFinding(
        emrPatientId,
        findingId == null || findingId.isBlank() ? UUID.randomUUID().toString() : findingId,
        item,
        level,
        baseline,
        current,
        unit,
        startedOn,
        days,
        quality == null ? PatternQuality.OK : quality,
        judgedFor == null ? today : judgedFor,
        summary == null || summary.isBlank()
            ? PatternSummary.of(item, level, baseline, current, unit, days)
            : summary,
        true);
  }
}
