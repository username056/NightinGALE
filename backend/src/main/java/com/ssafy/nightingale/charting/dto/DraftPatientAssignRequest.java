package com.ssafy.nightingale.charting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 자동 매칭이 틀렸거나 후보가 여러 명일 때 간호사가 초안의 환자를 직접 지정한다. */
public record DraftPatientAssignRequest(
    @NotNull @PositiveOrZero Integer version, @NotBlank String patientId) {}
