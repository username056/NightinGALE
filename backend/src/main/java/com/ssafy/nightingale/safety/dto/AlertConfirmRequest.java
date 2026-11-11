package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.safety.ConfirmResult;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** 간호사의 낙상 경보 현장 확인. */
public record AlertConfirmRequest(
    @Schema(description = "확인 결과. 낙상·낙상 의심은 FALL·NOT_FALL, 위험 구역 접근은 CHECKED", example = "FALL")
        @NotNull
        ConfirmResult result) {}
