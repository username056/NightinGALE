package com.ssafy.nightingale.mockemr.nursing.dto;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import com.ssafy.nightingale.mockemr.nursing.domain.RecordField;
import com.ssafy.nightingale.mockemr.nursing.domain.TemplateType;
import java.time.Instant;
import java.util.List;

/** 환자별 간호기록 목록의 항목(MEMR-06). 환자 ID 는 요청에 있으므로 넣지 않는다. */
public record NursingRecordResponse(
    String recordId,
    TemplateType templateType,
    List<RecordField> fields,
    String authorStaffId,
    Instant recordedAt,
    Instant createdAt,
    String source) {

  public static NursingRecordResponse from(NursingRecord record) {
    return new NursingRecordResponse(
        record.recordId(),
        record.templateType(),
        record.fields(),
        record.authorStaffId(),
        record.recordedAt(),
        record.createdAt(),
        record.source());
  }
}
