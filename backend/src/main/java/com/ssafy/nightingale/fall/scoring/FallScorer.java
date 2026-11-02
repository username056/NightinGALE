package com.ssafy.nightingale.fall.scoring;

import java.util.Optional;

/** 낙상 AI 서버(FD-02). 창 하나를 보내 점수를 받는다. */
public interface FallScorer {

  /** AI 서버 주소가 없으면 false. 이때는 가속도를 저장만 하고 판정하지 않는다 */
  boolean enabled();

  /**
   * @return 점수. AI 가 응답하지 않거나 응답이 비었으면 빈 값(그 창은 누락으로 처리)
   */
  Optional<WindowScore> score(ScoreRequest request);
}
