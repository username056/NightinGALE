package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** 방문 시작 결과. */
public record VisitStartResponse(
    @Schema(description = "방문 ID", example = "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e") UUID visitId,
    @Schema(
            description = "태그로 찾은 환자 ID. 태그–환자 연결(S15P31C101-256)이 붙기 전까지는 null",
            example = "P-0003",
            nullable = true)
        String patientId) {}
