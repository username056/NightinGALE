package com.ssafy.nightingale.charting.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 확정 전 초안 폐기 요청. 확정·수정과 같은 낙관적 잠금 버전을 사용한다. */
public record DraftDiscardRequest(@NotNull @PositiveOrZero Integer version) {}
