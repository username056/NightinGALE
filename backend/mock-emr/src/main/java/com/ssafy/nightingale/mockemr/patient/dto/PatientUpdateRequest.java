package com.ssafy.nightingale.mockemr.patient.dto;

import com.ssafy.nightingale.mockemr.patient.domain.PatientStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * 환자 수정(MEMR-04). 보낸 값만 바꾸고, 보내지 않았거나 null 인 값은 그대로 둔다. 오류 문구는 응답 detail 에 그대로 나간다.
 *
 * <p>모르는 필드 이름은 무시되므로(예: bed), 바꿀 값이 하나도 없으면 400 으로 알려 준다.
 */
public record PatientUpdateRequest(
    @Schema(example = "306호") @Pattern(regexp = ".*\\S.*", message = "roomName 을 입력하세요.")
        String roomName,
    @Schema(example = "2") @Positive(message = "bedNo 는 1 이상이어야 합니다.") Integer bedNo,
    @Schema(example = "true") Boolean fallHighRisk,
    @Schema(example = "ADMITTED") PatientStatus status) {

  public boolean isEmpty() {
    return roomName == null && bedNo == null && fallHighRisk == null && status == null;
  }
}
