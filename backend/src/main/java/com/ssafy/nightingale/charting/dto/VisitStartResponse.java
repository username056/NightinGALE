package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** 방문 시작 결과. */
public record VisitStartResponse(
    @Schema(description = "방문 ID", example = "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e") UUID visitId,
    @Schema(
            description = "태그로 찾은 환자 ID. 미등록·미연결 태그면 null(방문은 열림, 초안은 환자 미정)",
            example = "P-0003",
            nullable = true)
        String patientId) {}
