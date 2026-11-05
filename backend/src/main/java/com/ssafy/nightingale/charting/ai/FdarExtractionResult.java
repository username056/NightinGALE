package com.ssafy.nightingale.charting.ai;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 근거 검증·출력 후검증을 마친 FDAR
 *
 * <ul>
 *   <li>fields: 값이 남은 필드만. 키는 TemplateCatalog 필드 키
 *   <li>nulledFields: 모델은 값을 줬지만 검증에서 null 로 바꾼 필드와 사유. 로그·품질 확인용
 *   <li>네 필드 모두 없는 결과도 정상 결과
 * </ul>
 */
public record FdarExtractionResult(
    Map<String, ExtractedField> fields, Map<String, NullReason> nulledFields) {

  public FdarExtractionResult {
    fields = Map.copyOf(fields);
    nulledFields = Map.copyOf(nulledFields);
  }

  public static FdarExtractionResult empty() {
    return new FdarExtractionResult(Map.of(), Map.of());
  }

  /** 검증된 필드 값과 근거. 근거 구간은 서버가 원본 발화 구간으로 채움(모델 값 아님) */
  public record ExtractedField(String value, List<EvidenceRef> evidence) {

    public ExtractedField {
      evidence = List.copyOf(evidence);
    }
  }

  public record EvidenceRef(UUID utteranceId, long startMs, long endMs) {}

  /** 모델 값을 버린 사유 */
  public enum NullReason {
    /** 값은 있으나 근거 별칭 없음 */
    NO_EVIDENCE,
    /** 이번 요청에서 발급하지 않은 별칭 포함 */
    INVALID_REFERENCE,
    /** 마스킹 토큰, 마스킹 명단의 이름, 전체 날짜·병실 번호 포함 */
    PATIENT_INFO_LEAKED,
    /** action 근거에 간호사(NURSE) 발화가 없음. 간호사 행위로 확인할 수 없음 */
    ACTION_WITHOUT_NURSE_EVIDENCE,
    /** 필드 길이 한도 초과. 모델이 요약 대신 대화를 옮겨 적은 경우 */
    TOO_LONG
  }
}
