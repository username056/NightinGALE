package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;

/**
 * 초안 생성 시 자동 환자 매칭 결과(#322)
 *
 * <ul>
 *   <li>MATCHED: emrPatientId·method 있음
 *   <li>REVIEW_REQUIRED: emrPatientId·method 없음, 간호사 지정 대기
 *   <li>reason: draft.patient_match_reason 에 그대로 저장. 환자 이름·태그 외 개인정보 미포함
 * </ul>
 */
public record PatientMatch(
    PatientMatchStatus status, String emrPatientId, PatientMatchMethod method, String reason) {

  static PatientMatch matched(String emrPatientId, String reason) {
    return new PatientMatch(
        PatientMatchStatus.MATCHED, emrPatientId, PatientMatchMethod.TAG_PROXIMITY, reason);
  }

  static PatientMatch reviewRequired(String reason) {
    return new PatientMatch(PatientMatchStatus.REVIEW_REQUIRED, null, null, reason);
  }

  public boolean isMatched() {
    return status == PatientMatchStatus.MATCHED;
  }
}
