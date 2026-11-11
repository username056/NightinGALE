package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.fall.scoring.WindowScore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 판정 단위 테스트용 샘플·점수 만들기. */
final class FallTestData {

  static final UUID DEVICE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
  static final String TAG = "patient-tag-09";

  /** 50Hz 샘플의 태그 시각 간격 */
  static final long STEP_MS = 20;

  /** 태그 시각 0 이 2026-11-03T05:00:00Z 가 되는 변환값 */
  static final long EPOCH_OFFSET_MS = 1_793_682_000_000L;

  private FallTestData() {}

  /** 기본값(50Hz·창 2초·간격 0.2초·연속 2·묶기 5초·밀림 한도 60초) */
  static NightingaleProperties.Fall settings() {
    return settings(Duration.ofSeconds(60));
  }

  static NightingaleProperties.Fall settings(Duration maxLag) {
    return new NightingaleProperties.Fall(
        "http://fall-ai.test",
        Duration.ofMillis(500),
        Duration.ofSeconds(1),
        50,
        Duration.ofSeconds(2),
        Duration.ofMillis(200),
        2,
        Duration.ofSeconds(5),
        maxLag,
        Duration.ofSeconds(5),
        Duration.ofMinutes(5),
        false,
        new NightingaleProperties.Mqtt(false, null, null, null, null, null),
        mmwave(false));
  }

  /** mmWave 확인(앞 5초·뒤 10초 인정, 5초 더 기다림, 2분 보관) */
  static NightingaleProperties.Mmwave mmwave(boolean gate) {
    return new NightingaleProperties.Mmwave(
        gate,
        Duration.ofSeconds(5),
        Duration.ofSeconds(10),
        Duration.ofSeconds(5),
        Duration.ofMinutes(2));
  }

  /** 순번 {@code fromSeq} 부터 {@code count} 개, 태그 시각은 순번 × 20ms */
  static TagSamples batch(String bootId, long fromSeq, int count) {
    List<Sample> samples = new ArrayList<>();
    for (long seq = fromSeq; seq < fromSeq + count; seq++) {
      samples.add(new Sample(seq, seq * STEP_MS, 0.0, 0.0, 1.0));
    }
    return new TagSamples(
        DEVICE_ID,
        TAG,
        bootId,
        "chest_left",
        8,
        EPOCH_OFFSET_MS,
        ClockBasis.SERVER,
        Source.AUTO,
        samples);
  }

  static WindowScore score(double score, String... evidence) {
    return new WindowScore(
        "test-model", 0.6, score, null, List.of(evidence), new WindowScore.AccelQuality(0.0, 0.0));
  }
}
