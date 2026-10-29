package com.ssafy.nightingale.realtime;

/**
 * 병동 실시간 통로({@code /ws/wards/{wardId}})로 메시지를 보내는 입구. 다른 도메인(경보·방문·위치 등)은 {@link WardSocketHandler}
 * 대신 이 인터페이스를 주입받는다.
 *
 * <p>type 은 {@link MessageTypes} 의 상수를 쓰거나 같은 {@code 영역.동작} 규칙으로 짓는다. payload 는 각 도메인이 record 로
 * 정의한다.
 */
public interface RealtimePublisher {

  /** 병동 구독자 전원에게 봉투를 보낸다. seq 는 병동별로 자동으로 1씩 올라가고, 모든 구독자가 같은 순서로 받는다. */
  void broadcast(String wardId, String type, Object payload);

  /** 병동에 마지막으로 보낸 seq. 아직 보낸 적이 없으면 0. 스냅샷(API-04)의 {@code seq} 로 쓴다. */
  long currentSeq(String wardId);
}
