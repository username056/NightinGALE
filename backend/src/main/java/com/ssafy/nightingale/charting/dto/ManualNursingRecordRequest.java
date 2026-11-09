package com.ssafy.nightingale.charting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 초안 없이 직접 작성해 EMR로 보낼 간호기록. */
public record ManualNursingRecordRequest(
    @NotNull(message = "clientRecordId를 입력하세요.") UUID clientRecordId,
    @NotBlank(message = "emrPatientId를 입력하세요.") String emrPatientId,
    Instant recordedAt,
    @NotEmpty(message = "fields를 하나 이상 입력하세요.")
        List<@NotNull(message = "fields에 빈 항목이 있습니다.") @Valid FieldValue> fields) {

  public record FieldValue(@NotBlank(message = "fieldKey를 입력하세요.") String fieldKey, String value) {}
}
