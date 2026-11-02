package com.ssafy.nightingale.charting;

/** 차팅 필드 값이 어디서 왔는지. 환자를 교정하면 PATIENT_INFO 값만 새 환자 기준으로 다시 채운다. */
public enum FieldSource {
  /** GMS가 발화에서 추출한 사실로 채운 값. */
  LLM,
  /** GMS 호출이 실패해 규칙 대체 문장으로 채운 값. */
  FALLBACK,
  /** EMR 환자·경보 정보에서 채운 값(병실, 침상, 낙상 고위험 여부 등). */
  PATIENT_INFO,
  /** 간호사가 직접 고친 값. */
  NURSE_EDIT
}
