package com.ssafy.nightingale.mockemr.nursing.domain;

import java.time.Instant;
import java.util.List;

/**
 * EMR 이 받은 간호기록. 우리 서버가 확정한 기록을 MEMR-05 로 보낸다.
 *
 * @param recordId EMR 이 붙인 기록 ID (예: EMR-REC-1001). 한 번 준 ID 는 초기화 뒤에도 다시 주지 않는다
 * @param externalId 보낸 쪽의 중복 방지 키. 같은 값이 다시 오면 새로 저장하지 않는다
 * @param recordedAt 간호 일시
 * @param fields 칸 목록. 받은 순서를 지킨다
 * @param createdAt EMR 이 받은 시각
 */
public record NursingRecord(
    String recordId,
    String externalId,
    String emrPatientId,
    String authorStaffId,
    Instant recordedAt,
    TemplateType templateType,
    List<RecordField> fields,
    String source,
    Instant createdAt) {}
