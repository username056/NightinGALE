package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import java.time.Instant;
import java.util.UUID;

/** 프론트가 EMR 입력창용 텍스트를 클립보드에 복사한 뒤 기록하는 MVP 결과. */
public record DraftCopyCompleteResponse(
    UUID draftId, DraftStatus status, Instant copiedAt, String copiedBy) {}
