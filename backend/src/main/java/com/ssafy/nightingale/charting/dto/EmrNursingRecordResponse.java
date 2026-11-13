package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * EMR 에 저장된 간호기록 한 건(환자 간호기록 목록 항목). EMR 응답에 양식 표시 이름과 작성자 이름을 붙인 것
 *
 * <ul>
 *   <li>병동에서 EMR 에 직접 쓴 기록과 우리가 보낸 기록(확정 초안 자동 전송, 간호기록 직접 작성)이 함께 온다. 둘은 {@code source} 로 구분
 *   <li>우리 DB 에 두지 않고 요청마다 EMR 에서 읽는다
 * </ul>
 */
public record EmrNursingRecordResponse(
    @Schema(description = "EMR 기록 ID", example = "EMR-REC-1003") String recordId,
    @Schema(
            description = "차팅 양식. 우리 양식(ROUNDING, FALL_FOLLOWUP)이 아니면 EMR 이 준 이름 그대로",
            example = "ROUNDING")
        String templateType,
    @Schema(nullable = true, description = "양식 표시 이름. 우리 양식이 아니면 null", example = "라운딩")
        String templateName,
    @Schema(description = "간호 일시") Instant recordedAt,
    @Schema(description = "작성 간호사 EMR 직원 ID", example = "N-001") String authorStaffId,
    @Schema(nullable = true, description = "작성 간호사 이름. 환자 병동 직원 명단에 없으면 null", example = "간호사 A")
        String authorName,
    @Schema(
            description = "기록을 넣은 시스템. NIGHTINGALE 이면 우리가 보낸 기록, 그 밖(EMR 등)은 병동에서 EMR 에 직접 쓴 기록",
            example = "EMR")
        String source,
    @Schema(description = "칸 목록. EMR 이 준 순서(우리 양식은 Focus·D·A·R)") List<Field> fields) {

  public EmrNursingRecordResponse {
    fields = List.copyOf(fields);
  }

  /**
   * 칸 하나
   *
   * @param label 양식의 표시 이름. 우리 양식에 없는 칸이면 fieldKey 그대로
   */
  public record Field(
      @Schema(example = "focus") String fieldKey,
      @Schema(example = "Focus") String label,
      @Schema(nullable = true, example = "야간 배회") String value) {}
}
