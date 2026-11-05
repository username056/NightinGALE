package com.ssafy.nightingale.charting.ai;

import java.util.List;
import java.util.Map;

/**
 * 모델이 돌려준 검증 전 FDAR. 키는 TemplateCatalog 필드 키(focus·data·action·response)
 *
 * <ul>
 *   <li>value: 모델이 쓴 문장 그대로(정규화 전)
 *   <li>evidenceRefs: 모델이 고른 근거 별칭 그대로(검증 전)
 * </ul>
 */
public record FdarModelOutput(Map<String, Field> fields) {

  public FdarModelOutput {
    fields = Map.copyOf(fields);
  }

  public record Field(String value, List<String> evidenceRefs) {

    public Field {
      evidenceRefs = evidenceRefs == null ? List.of() : List.copyOf(evidenceRefs);
    }
  }
}
