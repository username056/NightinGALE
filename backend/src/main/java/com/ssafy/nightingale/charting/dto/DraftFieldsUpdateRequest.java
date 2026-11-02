package com.ssafy.nightingale.charting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

/** 간호사가 오른쪽 차팅 입력창의 필드만 임시 저장할 때 보내는 값. */
public record DraftFieldsUpdateRequest(
    @NotNull @PositiveOrZero Integer version, @NotEmpty List<@Valid FieldValue> fields) {

  public record FieldValue(@NotBlank String fieldKey, String value) {}
}
