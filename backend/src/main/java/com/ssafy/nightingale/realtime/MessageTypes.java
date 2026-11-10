package com.ssafy.nightingale.realtime;

/**
 * 실시간 통로 메시지 종류({@link Envelope#type()}). 이름 규칙은 {@code 영역.동작}. payload 형식은 노션 API 명세서 'WebSocket
 * 메시지' 절을 따르고, 웹 대시보드({@code frontend/src/realtime/envelope.ts})와 이름·필드를 맞춘다.
 *
 * <p>경보·방문·차팅·미처리({@code safety.event.*}, {@code visit.changed}, {@code charting.*}, {@code
 * pending.changed})는 차팅 쪽이 같은 규칙으로 정의한다. 차팅 메시지는 {@code charting.ChartingMessageTypes}.
 */
public final class MessageTypes {

  /** 환자 위치가 바뀜. 환자당 1초에 최대 2번(POS-02). */
  public static final String POSITION_UPDATED = "position.updated";

  /** 감시 상태가 바뀜. 감시 안 됨 시작·해제(POS-07). */
  public static final String MONITORING_CHANGED = "monitoring.changed";

  /**
   * 이상행동 판정(watch·change·recovered)이 새로 나옴. 환자 카드 표시(BHV-03). 경보는 따로 {@code safety.event.created}.
   */
  public static final String PATTERN_DETECTED = "pattern.detected";

  /** EMR 에서 환자 정보가 바뀜. 침상, 낙상 고위험, 입·퇴원(EMR-03). 받으면 환자 목록을 다시 부른다. */
  public static final String PATIENT_CHANGED = "patient.changed";

  /** 장비 연결 상태가 바뀜. 센서 연결 상태 패널(FE-12)이 쓴다(DEV-03, 후순위). */
  public static final String DEVICE_STATUS = "device.status";

  /**
   * 게이트웨이(앵커)와 태그 사이 UWB 측거 결과. 시험 중 거리를 보기 위한 것으로 {@code nightingale.fall.uwb-debug} 가 켜져 있을 때만
   * 보낸다. 웹 대시보드는 쓰지 않는다. 정식 위치 입력은 S15P31C101-497.
   */
  public static final String UWB_RANGE = "uwb.range";

  private MessageTypes() {}
}
