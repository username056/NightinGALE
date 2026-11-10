package com.ssafy.nightingale.behavior;

import java.time.Instant;

/**
 * 집계에 쓰는 위치 한 점({@code position_log} 한 행).
 *
 * @param measuredAt 측정 시각(UTC)
 * @param x 병동 도면 좌표 x(m)
 * @param y 병동 도면 좌표 y(m)
 * @param zoneId 구역. 없으면 null
 * @param valid 상태가 valid 면 true, degraded 면 false
 */
public record PositionSample(
    Instant measuredAt, double x, double y, String zoneId, boolean valid) {}
