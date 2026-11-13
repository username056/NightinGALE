package com.ssafy.nightingale.charting;

/** AI 참고값(initialSource)과 간호사 작성값(source)의 출처. 환자 변경은 AI 참고본 전체를 무효화한다. */
public enum FieldSource {
  /** GMS가 발화에서 추출한 사실로 채운 값. */
  LLM,
  /** 과거 규칙 대체 문장. 기존 데이터 호환용이며 현재 생성 경로는 사용하지 않는다. */
  FALLBACK,
  /**
   * EMR 환자·경보·양식 정보로 채운 값. 지금은 응답에서만 쓴다(낙상 후속 기록 Focus "낙상", {@link TemplateCatalog#aiPreset}). 예전
   * 데이터에도 남아 있다.
   */
  PATIENT_INFO,
  /** 간호사가 직접 고친 값. */
  NURSE_EDIT
}
