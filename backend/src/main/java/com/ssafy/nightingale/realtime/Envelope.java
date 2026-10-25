package com.ssafy.nightingale.realtime;

import java.time.Instant;

/**
 * WebSocket 으로 보내는 모든 메시지의 공통 봉투.
 *
 * @param type 메시지 종류. {@code 영역.동작} 형식으로 쓴다. 예) {@code position.updated}, {@code
 *     safety.event.created}, {@code task.changed}, {@code charting.draft.ready}
 * @param seq 병동별로 1씩 증가하는 순번. 클라이언트가 유실·순서 바뀜을 알 수 있다
 * @param ts 서버가 봉투를 만든 시각(UTC). 측정 시각은 payload 안에 따로 둔다
 * @param payload 종류별 내용. 각 도메인이 record 로 정의한다
 */
public record Envelope(String type, long seq, Instant ts, Object payload) {}
