package com.ssafy.nightingale.route;

import java.time.Instant;

/**
 * 위치 이력({@code position_log}) 한 점.
 *
 * @param at 측정 시각(UTC)
 * @param x 병동 도면 좌표 x(m)
 * @param y 병동 도면 좌표 y(m)
 * @param zoneId 구역. 없으면 null
 * @param replay 재생·시연 위치면 true
 */
public record TripPoint(Instant at, double x, double y, String zoneId, boolean replay) {}
