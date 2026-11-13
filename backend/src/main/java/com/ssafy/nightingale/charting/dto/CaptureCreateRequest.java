package com.ssafy.nightingale.charting.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ssafy.nightingale.charting.TemplateType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** CHT-01 라운딩 접수(/api/captures) 입력 계약. 업로드된 음성 자산과 시간순 STT 결과를 연결한다. */
public record CaptureCreateRequest(
    @Schema(description = "앱이 생성한 재시도 중복 방지 ID") @NotNull UUID clientCaptureId,
    @Schema(description = "구술 시각(UTC)", example = "2026-11-03T05:12:30Z") @NotNull
        Instant capturedAt,
    @Schema(description = "차팅 양식", example = "ROUNDING") @NotNull TemplateType templateType,
    @ArraySchema(
            arraySchema =
                @Schema(
                    description =
                        "1.5m 안의 환자 태그 ID를 가까운 순서로 보낸다. 배열 순서가 곧 후보 순서다. 후보가 없으면 빈 배열."
                            + " 등록되지 않은 태그도 그대로 저장하며, 같은 ID를 두 번 보내면 400",
                    example = "[\"patient-tag-01\"]"))
        @NotNull
        List<@NotBlank String> candidateTagIds,
    @Schema(
            description =
                "FALL_FOLLOWUP이면 대상 낙상 경보 ID(필수). ROUNDING이면 null. 그 경보에 이미 후속 기록이 붙어 있으면"
                    + " 이 접수는 ROUNDING(alertId 없음)으로 저장한다",
            example = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f",
            nullable = true)
        UUID alertId,
    @Schema(
            description =
                "녹음한 방문 ID(POST /api/visits 응답). FALL_FOLLOWUP 은 이 방문이 낙상에 대응한 방문(낙상 순간 곁에 있었거나 낙상 뒤 그 환자에게 처음"
                    + " 온 방문)일 때만 후속 기록이 되고, 아니면(없거나 다른 방문) ROUNDING 으로 저장한다",
            example = "3c1f2e4d-5a6b-4c7d-8e9f-0a1b2c3d4e5f",
            nullable = true)
        UUID visitId,
    @Schema(description = "백엔드가 발급하고 업로드 완료를 확인한 원본 음성 자산") @Valid @NotNull AudioReferenceDto audio,
    @ArraySchema(arraySchema = @Schema(description = "발화 목록. 1개 이상")) @NotEmpty
        List<@Valid @NotNull UtteranceDto> utterances) {

  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "발화 sequence는 1부터 배열 순서대로 증가해야 합니다.")
  public boolean isUtteranceSequenceValid() {
    if (utterances == null || utterances.isEmpty()) {
      return true;
    }
    for (int index = 0; index < utterances.size(); index++) {
      UtteranceDto utterance = utterances.get(index);
      if (utterance == null || utterance.sequence() == null || utterance.sequence() != index + 1) {
        return false;
      }
    }
    return true;
  }

  /** 시작 시각은 오름차순이어야 하지만 서로 다른 화자의 발화 시간 구간은 겹칠 수 있다. */
  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "발화 startMs는 시간순으로 와야 합니다.")
  public boolean isUtteranceStartOrderValid() {
    if (utterances == null || utterances.isEmpty()) {
      return true;
    }
    Long previousStartMs = null;
    for (UtteranceDto utterance : utterances) {
      if (utterance == null || utterance.startMs() == null) {
        continue;
      }
      if (previousStartMs != null && utterance.startMs() < previousStartMs) {
        return false;
      }
      previousStartMs = utterance.startMs();
    }
    return true;
  }

  /** 후보 순서를 그대로 저장하므로 같은 태그가 두 자리에 들어갈 수 없다(uk_capture_candidate_tag). 등록 여부는 보지 않는다. */
  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "candidateTagIds에 같은 태그 ID가 두 번 들어 있습니다.")
  public boolean isCandidateTagIdsUnique() {
    return candidateTagIds == null
        || new HashSet<>(candidateTagIds).size() == candidateTagIds.size();
  }

  /** 낙상 후처리는 대상 경보가 있어야 하고, 라운딩은 경보와 묶지 않는다. 경보 존재 여부는 서비스에서 확인한다. */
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
}
