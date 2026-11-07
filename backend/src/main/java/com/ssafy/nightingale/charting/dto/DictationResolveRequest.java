package com.ssafy.nightingale.charting.dto;

import jakarta.validation.constraints.NotBlank;

/** 환자 미정 구술의 환자 선택. 웹 {@code api.resolveDictation} 본문 */
public record DictationResolveRequest(@NotBlank String emrPatientId) {}
