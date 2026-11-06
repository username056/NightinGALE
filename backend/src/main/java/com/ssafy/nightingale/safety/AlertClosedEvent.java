package com.ssafy.nightingale.safety;

import java.util.UUID;

/** 경보가 이번 트랜잭션에서 실제로 CLOSED가 됐다는 커밋 후 알림 신호. */
public record AlertClosedEvent(UUID alertId) {}
