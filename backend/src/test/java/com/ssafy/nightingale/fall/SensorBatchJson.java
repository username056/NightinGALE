package com.ssafy.nightingale.fall;

import java.util.StringJoiner;

/** FD-01 요청 본문 만들기. 50Hz 샘플, 태그 시각은 순번 × 20ms */
final class SensorBatchJson {

  private SensorBatchJson() {}

  /** 태그 하나, 순번 {@code fromSeq} 부터 {@code count} 개 */
  static String batch(String tagId, String bootId, long fromSeq, int count) {
    return batch(tagId, bootId, fromSeq, count, false, null);
  }

  static String batch(
      String tagId,
      String bootId,
      long fromSeq,
      int count,
      boolean clockSynced,
      Long lastSampleRxAtMs) {
    StringJoiner samples = new StringJoiner(",", "[", "]");
    for (long seq = fromSeq; seq < fromSeq + count; seq++) {
      samples.add(
          "{\"seq\": %d, \"tMs\": %d, \"ax\": 0.02, \"ay\": -0.01, \"az\": 0.99}"
              .formatted(seq, seq * 20));
    }
    return """
        {"gatewayId": "c33-01", "clockSynced": %s,
         "accel": [{"tagId": "%s", "bootId": "%s", "placement": "chest_left", "rangeG": 8,
                    "lastSampleRxAtMs": %s, "battery": 87, "samples": %s}]}
        """
        .formatted(clockSynced, tagId, bootId, lastSampleRxAtMs, samples);
  }
}
