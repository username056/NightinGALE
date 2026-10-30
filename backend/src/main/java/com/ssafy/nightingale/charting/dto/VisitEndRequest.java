package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** 방문 종료. */
public record VisitEndRequest(
    @Schema(description = "종료 시각(UTC)", example = "2026-11-03T05:19:14Z") @NotNull
        Instant endedAt) {}
