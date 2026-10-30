package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.TemplateType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * CHT-01 구술 접수(/api/captures) 입력 계약(S15P31C101-317). 서버는 음성을 받지 않는다. STT·화자 분리와 원본 음성 폐기는 앱 담당이다.
 */
public record CaptureCreateRequest(
    @Schema(description = "구술 시각(UTC)", example = "2026-11-03T05:12:30Z") @NotNull
        Instant capturedAt,
    @Schema(description = "차팅 양식", example = "ROUNDING") @NotNull TemplateType templateType,
    @ArraySchema(
            arraySchema =
                @Schema(
                    description = "근접 후보 태그 ID. 근처에 태그가 없으면 빈 배열",
                    example = "[\"patient-tag-01\"]"))
        @NotNull
        List<@NotBlank String> candidateTagIds,
    @Schema(
            description = "낙상 후처리 구술이면 대상 경보 ID. 그 외 null",
            example = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f",
            nullable = true)
        UUID alertId,
    @ArraySchema(arraySchema = @Schema(description = "발화 목록. 1개 이상")) @NotEmpty
        List<@Valid @NotNull UtteranceDto> utterances) {}
