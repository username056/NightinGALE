package com.ssafy.nightingale.mockemr.nursing.dto;

import com.ssafy.nightingale.mockemr.nursing.domain.NursingRecord;
import java.time.Instant;

/** 간호기록 저장 결과(MEMR-05). 같은 externalId 를 다시 보내면 처음 저장한 기록의 값이 온다. */
public record NursingRecordSavedResponse(String recordId, Instant createdAt) {

  public static NursingRecordSavedResponse from(NursingRecord record) {
    return new NursingRecordSavedResponse(record.recordId(), record.createdAt());
  }
}
