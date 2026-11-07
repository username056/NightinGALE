package com.ssafy.nightingale.emr.client;

import java.time.Duration;

/** 간호기록 저장 한 번의 결과 */
public sealed interface NursingRecordSendResult {

  /** EMR 에 기록이 있음. 새로 저장(201)이든 같은 externalId 의 처음 기록(200)이든 같음 */
  record Saved(String recordId) implements NursingRecordSendResult {}

  /**
   * 저장되지 않았거나 저장 여부를 모름
   *
   * @param certainty 저장되지 않은 게 확실한지
   * @param retryable 같은 본문으로 다시 보낼 만한지
   * @param retryAfter EMR 이 알려 준 다음 시도까지의 시간(429 의 Retry-After). 없으면 null
   */
  record Failure(
      NursingRecordSendError error, Certainty certainty, boolean retryable, Duration retryAfter)
      implements NursingRecordSendResult {

    public Failure(NursingRecordSendError error, Certainty certainty, boolean retryable) {
      this(error, certainty, retryable, null);
    }

    public boolean uncertain() {
      return certainty == Certainty.UNKNOWN;
    }
  }

  /** 저장 확실성 */
  enum Certainty {
    /** EMR 이 거절했거나 요청이 닿기 전에 실패해서 저장되지 않은 게 확실함 */
    NOT_SAVED,
    /** 요청이 닿았을 수 있어 저장됐는지 모름 */
    UNKNOWN
  }
}
