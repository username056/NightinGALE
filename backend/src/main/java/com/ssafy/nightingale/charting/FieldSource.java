package com.ssafy.nightingale.charting;

/** AI 참고값(initialSource)과 간호사 작성값(source)의 출처. 환자 변경은 AI 참고본 전체를 무효화한다. */
public enum FieldSource {
  /** GMS가 발화에서 추출한 사실로 채운 값. */
  LLM,
  /** 과거 규칙 대체 문장. 기존 데이터 호환용이며 현재 생성 경로는 사용하지 않는다. */
  FALLBACK,
  /** 과거 EMR 환자·경보 정보로 채운 값. 기존 데이터 호환용. */
  PATIENT_INFO,
  /** 간호사가 직접 고친 값. */
  NURSE_EDIT
}
