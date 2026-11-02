package com.ssafy.nightingale.charting.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 간호사가 검토를 마치고 확정할 때 보내는 값. 환자는 확정 전에 별도 API로 배정되어 있어야 한다. */
public record DraftConfirmRequest(@NotNull @PositiveOrZero Integer version) {}
