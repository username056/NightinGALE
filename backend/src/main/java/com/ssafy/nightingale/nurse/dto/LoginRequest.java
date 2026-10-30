package com.ssafy.nightingale.nurse.dto;

import com.ssafy.nightingale.nurse.domain.Shift;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** 오류 문구는 응답 detail 에 그대로 나간다. shift 를 빼면 서버가 현재 시각으로 정한다. */
public record LoginRequest(
    @Schema(example = "nurse01") @NotBlank(message = "loginId 를 입력하세요.") String loginId,
    @Schema(example = "demo1234") @NotBlank(message = "password 를 입력하세요.") String password,
    @Schema(example = "NIGHT", nullable = true) Shift shift) {}
