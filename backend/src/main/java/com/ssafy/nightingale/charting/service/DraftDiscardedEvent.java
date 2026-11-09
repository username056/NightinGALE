package com.ssafy.nightingale.charting.service;

import java.time.Instant;
import java.util.UUID;

/** 초안 폐기 트랜잭션에서 발행. 행 삭제 뒤 필요한 값은 이벤트에 복사해 커밋 후 처리한다. */
public record DraftDiscardedEvent(
    UUID draftId,
    UUID audioAssetId,
    String emrPatientId,
    String captureWardId,
    Instant discardedAt) {}
