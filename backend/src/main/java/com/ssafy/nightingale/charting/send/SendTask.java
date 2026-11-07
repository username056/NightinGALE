package com.ssafy.nightingale.charting.send;

import java.util.UUID;

/**
 * worker 큐에 넣는 전송 작업. 큐에서는 선점하지 않고 worker 가 HTTP 직전에 선점(큐 대기 시간은 lease·attempt 에 안 들어감)
 *
 * @param readAttempt 후보를 읽었을 때의 {@code send_attempt}. 재시도·회수 선점의 CAS 비교값. 최초 전송·다시 보내기는 쓰지 않음
 */
record SendTask(UUID draftId, Kind kind, int readAttempt) {

  static SendTask initial(UUID draftId) {
    return new SendTask(draftId, Kind.INITIAL, 0);
  }

  static SendTask manual(UUID draftId) {
    return new SendTask(draftId, Kind.MANUAL, 0);
  }

  enum Kind {
    /** CONFIRMED → 최초 전송 */
    INITIAL,
    /** 결과가 반영된 재시도 대기 건(next_send_at 이 지남) */
    RETRY,
    /** 결과가 반영되지 않은 채 lease 를 넘긴 SENDING. 저장 여부를 모름 */
    STALE,
    /** 간호사가 요청한 SEND_UNKNOWN 다시 보내기. 상한을 보지 않고 요청 1번에 HTTP 1번 */
    MANUAL
  }
}
