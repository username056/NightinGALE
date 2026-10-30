package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** 구술 접수 결과. 환자 식별·초안 생성은 비동기라 접수 ID 만 돌려주고, 초안이 준비되면 실시간 통로로 알린다. */
public record CaptureCreateResponse(
    @Schema(description = "접수 ID", example = "3a4b5c6d-7e8f-4a0b-9c1d-2e3f4a5b6c7d")
        UUID captureId) {}
