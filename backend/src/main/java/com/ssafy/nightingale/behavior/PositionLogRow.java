package com.ssafy.nightingale.behavior;

import java.time.Instant;
import java.util.UUID;

/** {@code position_log} 에 쓸 한 행. {@link PositionLogWriter} 가 모아 두었다가 묶어서 넣는다. */
public record PositionLogRow(
    UUID deviceId,
    Instant measuredAt,
    double x,
    double y,
    String zoneId,
    boolean valid,
    boolean replay) {}
