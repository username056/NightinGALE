package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationState;
import com.ssafy.nightingale.charting.TemplateType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 환자별 초안 목록 항목
 *
 * <ul>
 *   <li>필드 현재 값만 포함. 발화·근거·음성은 상세 조회({@code GET /api/drafts/{draftId}})
 * </ul>
 */
public record DraftSummaryResponse(
    UUID draftId,
    UUID captureId,
    @Schema(description = "동시 수정 감지용 버전") int version,
    DraftStatus status,
    TemplateType templateType,
    @Schema(description = "구술 시각") Instant capturedAt,
    @Schema(nullable = true) Instant confirmedAt,
    @Schema(description = "양식 순서의 필드 현재 값. 값이 없으면 null") List<FieldValueView> fields,
    @Schema(description = "READY, WAITING_PATIENT, GENERATING, FAILED")
        GenerationState generationState,
    @Schema(description = "AI 참고본 값. 간호사 작성 fields와 별도") List<FieldValueView> aiFields,
    int generationRevision) {

  public record FieldValueView(String fieldKey, @Schema(nullable = true) String value) {}
}
