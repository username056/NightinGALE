package com.ssafy.nightingale.emr.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;

/**
 * EMR 에 저장된 간호기록 한 건. Mock EMR MEMR-06 응답 항목과 같은 필드. 병동에서 EMR 에 직접 쓴 기록과 우리가 보낸 기록({@code source}
 * NIGHTINGALE)이 함께 온다.
 *
 * <p>환자 정보처럼 메모리·DB 에 두지 않고 요청마다 읽어 넘긴다.
 *
 * @param recordId EMR 이 붙인 기록 ID (예: EMR-REC-1003)
 * @param templateType 차팅 양식 이름. 우리 양식({@code ROUNDING}, {@code FALL_FOLLOWUP})이 아닐 수도 있어 문자열로 받는다
 * @param fields 칸 목록. EMR 이 준 순서
 * @param recordedAt 간호 일시
 * @param createdAt EMR 이 기록을 받은 시각
 * @param source 기록을 넣은 시스템 (예: EMR, NIGHTINGALE)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EmrSavedNursingRecord(
    String recordId,
    String templateType,
    List<Field> fields,
    String authorStaffId,
    Instant recordedAt,
    Instant createdAt,
    String source) {

  public EmrSavedNursingRecord {
    fields = fields == null ? List.of() : List.copyOf(fields);
  }

  /** 칸 하나 */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Field(String key, String value) {}
}
