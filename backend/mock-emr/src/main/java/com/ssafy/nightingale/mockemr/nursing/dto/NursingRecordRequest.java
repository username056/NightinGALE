package com.ssafy.nightingale.mockemr.nursing.dto;

import com.ssafy.nightingale.mockemr.nursing.domain.TemplateType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;

/**
 * 간호기록 저장(MEMR-05). 우리 서버가 확정한 기록을 보낸다. 오류 문구는 응답 detail 에 그대로 나간다.
 *
 * @param externalId 보낸 쪽의 중복 방지 키(예: DRAFT-{draftId}). 다시 보낼 때도 같은 값을 쓴다
 * @param recordedAt 간호 일시(UTC)
 * @param fields 칸 목록. 순서대로 화면에 보인다
 * @param source 보낸 시스템(예: NIGHTINGALE)
 */
public record NursingRecordRequest(
    @Schema(example = "DRAFT-3c4d5e6f-7a8b-4c9d-8e0f-1a2b3c4d5e6f")
        @NotBlank(message = "externalId 를 입력하세요.")
        String externalId,
    @Schema(example = "P-0003") @NotBlank(message = "emrPatientId 를 입력하세요.") String emrPatientId,
    @Schema(example = "N-002") @NotBlank(message = "authorStaffId 를 입력하세요.") String authorStaffId,
    @Schema(example = "2026-11-12T12:44:00Z") @NotNull(message = "recordedAt 을 입력하세요.")
        Instant recordedAt,
    @Schema(example = "FALL_FOLLOWUP") @NotNull(message = "templateType 을 입력하세요.")
        TemplateType templateType,
    @NotEmpty(message = "fields 를 하나 이상 보내세요.")
        List<@NotNull(message = "fields 에 빈 항목이 있습니다.") @Valid Field> fields,
    @Schema(example = "NIGHTINGALE") @NotBlank(message = "source 를 입력하세요.") String source) {

  /** 칸 하나. 값은 빈 문자열이어도 된다(말하지 않은 칸). */
  public record Field(
      @Schema(example = "focus") @NotBlank(message = "fields 의 key 를 입력하세요.") String key,
      @Schema(example = "낙상") @NotNull(message = "fields 의 value 를 입력하세요.") String value) {}
}
