package com.ssafy.nightingale.behavior.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code GET /api/patients/{emrPatientId}/mobility} 응답.
 *
 * @param from 첫 날
 * @param to 마지막 날(어제)
 * @param baselineDays 최근 14일 중 기준선에 쓸 수 있는 날 수(ok 이고 보행 속도가 있는 날)
 * @param baselineStatus {@code learning}(7일 미만, 판정 안 함) / {@code ready}
 * @param days 하루 집계, 날짜 오름차순. 집계가 없는 날은 빠진다
 * @param findings 판정, 날짜·항목 순
 */
public record MobilityHistoryResponse(
    String emrPatientId,
    LocalDate from,
    LocalDate to,
    int baselineDays,
    String baselineStatus,
    List<DailyMobilityView> days,
    List<FindingView> findings) {}
