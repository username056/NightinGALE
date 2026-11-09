package com.ssafy.nightingale.charting.dto;

import java.time.Instant;
import java.util.UUID;

/** DB에서 초안·접수가 삭제된 결과. RustFS 객체 삭제는 커밋 뒤 비동기로 진행된다. */
public record DraftDiscardResponse(UUID draftId, Instant discardedAt) {}
