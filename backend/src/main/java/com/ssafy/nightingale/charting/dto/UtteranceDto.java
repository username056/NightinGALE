package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.Speaker;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 화자가 구분된 발화 한 개. 음성이 아니라 앱에서 STT 를 마친 텍스트다. 초안이 EMR 로 전송되면 삭제한다. */
public record UtteranceDto(
    @Schema(description = "화자", example = "PATIENT") @NotNull Speaker speaker,
    @Schema(description = "발화 내용", example = "오늘 아침부터 머리가 아파요.") @NotBlank String text,
    @Schema(description = "구술 시작 기준 초", example = "3") @NotNull @PositiveOrZero Integer startSec) {}
