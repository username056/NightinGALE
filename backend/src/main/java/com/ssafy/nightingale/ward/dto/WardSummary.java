package com.ssafy.nightingale.ward.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 병동 목록 항목. */
public record WardSummary(
    @Schema(description = "병동 ID (EMR 병동 ID)", example = "ward-3") String wardId,
    @Schema(description = "이름", example = "3병동") String name,
    @Schema(description = "지금 쓰는 배치 버전. 배치가 없으면 null", example = "sim-layout-01", nullable = true)
        String configVersion) {}
