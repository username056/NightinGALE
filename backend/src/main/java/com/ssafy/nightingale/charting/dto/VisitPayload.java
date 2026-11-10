package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.domain.Visit;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code visit.changed} payload 이자 스냅샷 {@code lastVisits} 항목. 웹 {@code Visit}({@code
 * frontend/src/api/types.ts})·앱 {@code Visit} 과 이름·값을 맞춘다.
 *
 * @param method 방문 방식. {@code uwb}(AUTO), {@code manual}(MANUAL), {@code replay}(REPLAY)
 * @param endedAt 종료 시각. 열린 방문이면 null
 */
public record VisitPayload(
    @Schema(example = "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e") UUID id,
    @Schema(example = "P-0003") String emrPatientId,
    @Schema(example = "김간호") String nurseName,
    Instant startedAt,
    @Schema(nullable = true) Instant endedAt,
    @Schema(example = "uwb") String method) {

  public static VisitPayload from(Visit visit) {
    return new VisitPayload(
        visit.getId(),
        visit.getEmrPatientId(),
        visit.getNurseName() == null ? visit.getStaffId() : visit.getNurseName(),
        visit.getStartedAt(),
        visit.getEndedAt(),
        switch (visit.getSource()) {
          case AUTO -> "uwb";
          case MANUAL -> "manual";
          case REPLAY -> "replay";
        });
  }
}
