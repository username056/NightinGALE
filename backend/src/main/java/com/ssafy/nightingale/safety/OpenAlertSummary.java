package com.ssafy.nightingale.safety;

import java.time.Instant;
import java.util.UUID;

/**
 * 현장 확인 전(OPEN) 경보 한 건. 미처리 목록(S15P31C101-593)이 씀
 *
 * @param kind 웹 경보 종류 값({@code fall}, {@code fall_suspected})
 * @param emrPatientId 태그에 연결된 환자가 없으면 null
 */
public record OpenAlertSummary(
    UUID alertId, String kind, String emrPatientId, Instant occurredAt) {}
