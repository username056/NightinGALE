package com.ssafy.nightingale.safety;

import java.util.UUID;

/**
 * 경보 생성 결과.
 *
 * @param alertId 경보 ID. 이미 받은 eventId 면 기존 경보 ID
 * @param duplicated 이미 받은 eventId 라 새로 만들지 않았는지
 */
public record CreatedAlert(UUID alertId, boolean duplicated) {}
