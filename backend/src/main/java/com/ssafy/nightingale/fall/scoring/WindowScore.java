package com.ssafy.nightingale.fall.scoring;

import java.util.List;

/**
 * FD-02 응답. 창 하나의 점수. AI 는 이전 창을 기억하지 않는다.
 *
 * @param modelVersion 배포 묶음 ID(모델·전처리·임계값·착용 조건)
 * @param threshold 이 모델의 임계값. 점수가 이 값 이상이면 그 창은 '울림'
 * @param score 0~1. 낙상 확률이 아님
 * @param windowEndTMs 창 마지막 샘플의 태그 시각(ms)
 * @param evidence 근거 코드(예: ACCEL_CHANGE). 없으면 빈 목록
 * @param accelQuality 창 안 결측·포화 비율. 없으면 null
 */
public record WindowScore(
    String modelVersion,
    Double threshold,
    Double score,
    Long windowEndTMs,
    List<String> evidence,
    AccelQuality accelQuality) {

  public WindowScore {
    evidence = evidence == null ? List.of() : List.copyOf(evidence);
  }

  /** 점수가 임계값 이상 */
  public boolean hit() {
    return score >= threshold;
  }

  /** 창 안 결측·포화 비율(0~1) */
  public record AccelQuality(Double missingRatio, Double saturatedRatio) {}
}
