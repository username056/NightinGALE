package com.ssafy.nightingale.charting.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.ssafy.nightingale.charting.Speaker;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/** 시간순 STT 발화 한 개. 원본 음성은 RustFS에 있고 이 객체는 재생 구간과 텍스트만 가진다. */
public record UtteranceDto(
    @Schema(description = "Capture 안의 발화 순서. 1부터 시작", example = "1") @NotNull @Positive
        Integer sequence,
    @Schema(description = "STT가 붙인 원래 화자 라벨", example = "SPEAKER_1") @NotBlank String speakerLabel,
    @Schema(description = "확인된 화자 역할. 모르면 UNKNOWN", example = "PATIENT") @NotNull Speaker speaker,
    @Schema(description = "발화 내용", example = "오늘 아침부터 머리가 아파요.") @NotBlank String text,
    @Schema(description = "음성 시작 기준 발화 시작(ms)", example = "3200") @NotNull @PositiveOrZero
        Long startMs,
    @Schema(description = "음성 시작 기준 발화 종료(ms)", example = "7100") @NotNull @PositiveOrZero
        Long endMs,
    @Schema(description = "STT 신뢰도 0~1. 제공하지 않으면 null", example = "0.94", nullable = true)
        @DecimalMin("0.0")
        @DecimalMax("1.0")
        Double confidence) {

  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "발화 종료 시각은 시작 시각보다 빠를 수 없습니다.")
  public boolean isTimeRangeValid() {
    return startMs == null || endMs == null || endMs >= startMs;
  }
}
