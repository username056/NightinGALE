package com.ssafy.nightingale.charting;

import java.util.Arrays;
import java.util.List;

/** 생성 결과는 DB에만 보관. API는 GenerationState만 제공한다. */
public enum GenerationOutcome {
  SUCCEEDED,
  SKIPPED_NO_MATCH,
  UNEXPECTED_ERROR,
  PRIVACY_CONTEXT_UNAVAILABLE,
  TIMEOUT,
  CONFIG_ERROR,
  RATE_LIMITED,
  UNAVAILABLE,
  INVALID_RESPONSE;

  private static final List<String> RETRYABLE_NAMES =
      Arrays.stream(values()).filter(GenerationOutcome::retryable).map(Enum::name).toList();

  /** SQL 후보 조회도 동일한 재시도 정책을 사용한다. */
  public static List<String> retryableNames() {
    return RETRYABLE_NAMES;
  }

  public boolean retryable() {
    return this == SKIPPED_NO_MATCH
        || this == PRIVACY_CONTEXT_UNAVAILABLE
        || this == TIMEOUT
        || this == RATE_LIMITED
        || this == UNAVAILABLE;
  }
}
