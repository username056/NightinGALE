package com.ssafy.nightingale.charting.ai;

import java.util.List;

/**
 * FDAR 생성 모델 호출 경계
 *
 * <ul>
 *   <li>운영: {@link GmsFdarModelClient}(SSAFY GMS, OpenAI 호환)
 *   <li>테스트: 실제 GMS 호출 없이 가짜 구현으로 대체
 * </ul>
 */
public interface FdarModelClient {

  /**
   * 마스킹·별칭 처리를 마친 발화로 FDAR 생성
   *
   * @return focus·data·action·response 네 키를 모두 가진 결과
   * @throws FdarExtractionException 호출·응답 형식 실패
   */
  FdarModelOutput generate(List<ConversationLine> lines);
}
