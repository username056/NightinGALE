package com.ssafy.nightingale.patient.dto;

import java.util.List;

/**
 * 실시간 {@code patient.changed} payload. 웹 {@code PatientChange} 타입과 같다. 내용은 보내지 않고, 받은 쪽이 환자 목록을 다시
 * 부른다.
 *
 * @param reason 바뀐 이유. 태그 연결은 TAG_LINKED, 해제는 TAG_UNLINKED
 */
public record PatientChangedPayload(List<String> emrPatientIds, String reason) {}
