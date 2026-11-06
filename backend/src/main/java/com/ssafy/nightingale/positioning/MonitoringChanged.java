package com.ssafy.nightingale.positioning;

import java.time.Instant;

/**
 * WebSocket {@code monitoring.changed} 의 payload 이자 스냅샷(API-04) {@code monitoring} 의 항목. 필드는 웹 대시보드
 * {@code frontend/src/api/types.ts} 의 {@code MonitoringChange} 와 같다.
 *
 * @param emrPatientId EMR 환자 ID
 * @param status 감시 중 / 감시 안 됨
 * @param reason 감시 안 됨의 이유. 감시 중이면 null
 * @param since 이 상태가 시작된 시각(서버 시각, UTC). 카드의 "n분 전부터"에 쓴다
 */
public record MonitoringChanged(
    String emrPatientId, MonitoringStatus status, MonitoringReason reason, Instant since) {}
