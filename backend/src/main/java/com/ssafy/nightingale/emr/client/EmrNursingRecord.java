package com.ssafy.nightingale.emr.client;

import java.time.Instant;
import java.util.List;

/**
 * EMR 에 저장할 간호기록 한 건(MEMR-05 요청 본문)
 *
 * @param externalId 보내는 쪽 기록 번호. EMR 은 같은 번호가 다시 오면 저장하지 않고 처음 기록을 돌려줌(재전송 안전). 초안은 {@code
 *     DRAFT-{draftId}}
 * @param recordedAt 간호한 시각
 * @param templateType 차팅 양식 이름({@code ROUNDING}, {@code FALL_FOLLOWUP})
 * @param fields 양식 순서의 칸 전부. 빈 칸은 빈 문자열(EMR 은 null 을 받지 않음)
 * @param source 보낸 시스템
 */
public record EmrNursingRecord(
    String externalId,
    String emrPatientId,
    String authorStaffId,
    Instant recordedAt,
    String templateType,
    List<Field> fields,
    String source) {

  public EmrNursingRecord {
    fields = List.copyOf(fields);
  }

  /** 칸 하나 */
  public record Field(String key, String value) {}
}
