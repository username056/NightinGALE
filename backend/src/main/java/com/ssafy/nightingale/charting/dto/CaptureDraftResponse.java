package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Capture 로 초안 찾기 결과
 *
 * <ul>
 *   <li>초안 생성 전·생성 실패 모두 {@code draftId = null}. 상태 구분은 S15P31C101-594
 * </ul>
 */
public record CaptureDraftResponse(
    @Schema(description = "접수 ID", example = "22222222-2222-2222-2222-222222222222") UUID captureId,
    @Schema(
            description = "초안 ID. 아직 없으면 null",
            example = "11111111-1111-1111-1111-111111111111",
            nullable = true)
        UUID draftId) {}
