package com.ssafy.nightingale.charting.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ssafy.nightingale.charting.TemplateType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 서버 처리 접수(B). /api/captures 와 같은 값에서 utterances 대신 기기 화자 분리 구간을 받는다. 서버가 STT·화자 붙이기·역할 배정을 해 발화를
 * 만든 뒤 /api/captures 와 같은 규칙으로 접수한다.
 */
public record ServerCaptureRequest(
    @Schema(description = "앱이 생성한 재시도 중복 방지 ID. /api/captures 와 같은 키 공간") @NotNull
        UUID clientCaptureId,
    @Schema(description = "녹음 시작 시각(UTC)") @NotNull Instant capturedAt,
    @Schema(description = "차팅 양식", example = "ROUNDING") @NotNull TemplateType templateType,
    @Schema(description = "가까운 순 환자 태그 ID") @NotNull List<@NotBlank String> candidateTagIds,
    @Schema(description = "FALL_FOLLOWUP 대상 경보 ID", nullable = true) UUID alertId,
    @Schema(description = "녹음한 방문 ID", nullable = true) UUID visitId,
    @Valid @NotNull AudioReferenceDto audio,
    @Schema(description = "기기 화자 분리 구간(초). 비어 있으면 모두 한 화자") @NotNull
        List<@Valid @NotNull SpeakerTurn> speakerTurns,
    @Schema(description = "클러스터 → 간호사 등록 음성 유사도(기기 계산). 등록이 없으면 비우거나 null", nullable = true)
        Map<Integer, Double> nurseSimilarity) {

  /** 화자 분리 구간 하나 */
  public record SpeakerTurn(
      @Schema(example = "0.0") double start,
      @Schema(example = "2.8") double end,
      @Schema(example = "0") int cluster) {}

  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "FALL_FOLLOWUP은 alertId가 필요하고, ROUNDING은 alertId를 보내지 않습니다.")
  public boolean isAlertIdMatchingTemplate() {
    if (templateType == null) {
      return true;
    }
    return switch (templateType) {
      case ROUNDING -> alertId == null;
      case FALL_FOLLOWUP -> alertId != null;
    };
  }

  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "candidateTagIds에 같은 태그 ID가 두 번 들어 있습니다.")
  public boolean isCandidateTagIdsUnique() {
    return candidateTagIds == null
        || new HashSet<>(candidateTagIds).size() == candidateTagIds.size();
  }
}
