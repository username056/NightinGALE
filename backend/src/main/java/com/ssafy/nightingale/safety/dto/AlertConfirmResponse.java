package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.safety.AlertStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** 현장 확인 결과. result=FALL 이면 낙상 후처리 초안이 만들어져 draftId 가 온다. */
public record AlertConfirmResponse(
    @Schema(description = "경보 ID", example = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f") UUID alertId,
    @Schema(description = "바뀐 상태", example = "CONFIRMED") AlertStatus status,
    @Schema(
            description = "낙상 후처리 초안 ID. result=FALL 일 때만 있고 그 외 null",
            example = "5d6c7b8a-9e0f-4a1b-8c2d-3e4f5a6b7c8d",
            nullable = true)
        UUID draftId) {}
