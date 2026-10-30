package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** 방문 종료 결과. */
public record VisitEndResponse(
    @Schema(description = "방문 ID", example = "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e") UUID visitId,
    @Schema(description = "방문 시간(초). 저장 구현 전까지는 null", example = "312", nullable = true)
        Integer durationSec) {}
