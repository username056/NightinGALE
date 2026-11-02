package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import java.time.Instant;
import java.util.UUID;

/** 초안 임시 저장 결과. 다음 요청은 증가한 version을 사용해야 한다. */
public record DraftUpdateResponse(
    UUID draftId, int version, DraftStatus status, Instant updatedAt) {}
