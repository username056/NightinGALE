package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.common.model.Source;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** 방문 시작. 간호사는 로그인 정보(JWT)에서 얻는다. */
public record VisitStartRequest(
    @Schema(description = "환자 태그 ID", example = "patient-tag-01") @NotBlank String tagId,
    @Schema(description = "시작 시각(UTC)", example = "2026-11-03T05:14:02Z") @NotNull
        Instant startedAt,
    @Schema(description = "입력 출처", example = "AUTO") @NotNull Source source) {}
