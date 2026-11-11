package com.ssafy.nightingale.fall.detect;

import java.util.Map;

/**
 * 가속도 낙상 판정을 경보로 만들기 전에 다른 근거로 확인한다(mmWave, {@link MmwaveGate}). 확인을 끄면 늘 바로 확인된 것으로 본다.
 *
 * <p>태그별 판정 스레드에서 부른다. 구현은 여러 태그 스레드와 수신 스레드에서 동시에 불려도 안전해야 한다.
 */
public interface FallConfirm {

  /** 확인을 쓰지 않는다. 지금처럼 가속도 판정만으로 경보를 만든다 */
  FallConfirm ALWAYS = alarm -> Decision.confirmed(null);

  /**
   * @param alarm 아직 경보로 만들지 않은 판정
   * @return 확인됨(경보를 만든다) / 기다림(다음 창이나 새 근거가 올 때 다시 묻는다) / 버림(기한 안에 근거가 없었다)
   */
  Decision check(FallAlarm alarm);

  enum State {
    CONFIRMED,
    WAITING,
    EXPIRED
  }

  /**
   * @param radar 확인 근거. 경보 payload 의 {@code radar} 로 들어간다. 확인을 쓰지 않으면 null
   */
  record Decision(State state, Map<String, Object> radar) {

    static final Decision WAITING = new Decision(State.WAITING, null);
    static final Decision EXPIRED = new Decision(State.EXPIRED, null);

    static Decision confirmed(Map<String, Object> radar) {
      return new Decision(State.CONFIRMED, radar);
    }
  }
}
