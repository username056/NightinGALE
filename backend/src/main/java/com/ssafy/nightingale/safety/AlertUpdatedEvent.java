package com.ssafy.nightingale.safety;

import java.util.UUID;

/** 경보의 도착·현장 확인 근거가 이번 트랜잭션에서 바뀌었다는 커밋 후 알림 신호. 상태 종료는 {@link AlertClosedEvent} */
public record AlertUpdatedEvent(UUID alertId) {}
