package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** 백엔드가 발급하고 업로드 완료를 확인한 원본 음성 자산을 Capture에 연결한다. */
public record AudioReferenceDto(
    @Schema(description = "백엔드가 발급한 음성 자산 ID") @NotNull UUID audioAssetId) {}
