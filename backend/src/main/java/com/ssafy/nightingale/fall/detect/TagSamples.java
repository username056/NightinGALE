package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.common.model.Source;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 새로 저장한 태그 샘플 묶음. 수신(FD-01)이 판정으로 넘긴다. 이미 받은 샘플은 빠져 있다.
 *
 * @param deviceId 태그 장치 ID
 * @param tagId 태그 코드(예: patient-tag-01)
 * @param epochOffsetMs 태그 단조 시각 → 공통 시각(epoch ms) 변환값
 * @param clockBasis 변환값을 게이트웨이 시계로 잡았는지, 서버 수신 시각으로 추정했는지
 * @param source 재생 데이터면 REPLAY. 경보에 그대로 넘긴다
 * @param samples 순번 오름차순
 */
public record TagSamples(
    UUID deviceId,
    String tagId,
    String bootId,
    String placement,
    int rangeG,
    long epochOffsetMs,
    ClockBasis clockBasis,
    Source source,
    List<Sample> samples) {

  public TagSamples {
    samples = List.copyOf(samples);
  }

  /** 태그 단조 시각을 공통 시각으로 */
  public Instant toInstant(long tMs) {
    return Instant.ofEpochMilli(tMs + epochOffsetMs);
  }
}
