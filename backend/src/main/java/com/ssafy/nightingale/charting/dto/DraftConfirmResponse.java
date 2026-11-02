package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import java.time.Instant;
import java.util.UUID;

/** 간호사가 초안을 확정한 결과. 확정자는 요청 본문이 아니라 로그인 토큰에서 정한다. */
public record DraftConfirmResponse(
    UUID draftId, DraftStatus status, Instant confirmedAt, String confirmedBy) {}
