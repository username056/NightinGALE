package com.ssafy.nightingale.patient.dto;

import com.ssafy.nightingale.patient.domain.PatientLink;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** 환자–태그 연결 한 건. */
public record PatientLinkResponse(
    @Schema(description = "연결 ID", example = "4a1d2c3b-5e6f-4a7b-8c9d-0e1f2a3b4c5d") UUID linkId,
    @Schema(description = "환자 태그 ID", example = "patient-tag-01") String tagId,
    @Schema(description = "EMR 환자 ID", example = "P-0003") String emrPatientId,
    @Schema(description = "연결 시작") Instant linkedAt) {

  public static PatientLinkResponse of(PatientLink link, String tagCode) {
    return new PatientLinkResponse(
        link.getId(), tagCode, link.getEmrPatientId(), link.getLinkedAt());
  }
}
