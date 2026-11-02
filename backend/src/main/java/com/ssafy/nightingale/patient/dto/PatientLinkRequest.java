package com.ssafy.nightingale.patient.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 태그에 연결할 환자. 오류 문구는 응답 detail 에 그대로 나간다. */
public record PatientLinkRequest(
    @Schema(description = "EMR 환자 ID", example = "P-0003")
        @NotBlank(message = "emrPatientId 를 입력하세요.")
        @Size(max = 64, message = "emrPatientId 는 64자 이내입니다.")
        String emrPatientId) {}
