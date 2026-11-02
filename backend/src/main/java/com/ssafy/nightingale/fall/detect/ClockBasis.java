package com.ssafy.nightingale.fall.detect;

import java.util.Locale;

/** 샘플의 공통 시각을 무엇으로 계산했는지. 경보 payload {@code clockBasis} 로 남겨 시각을 얼마나 믿을지 알 수 있게 한다. */
public enum ClockBasis {

  /** 게이트웨이(NTP 동기)가 샘플을 받은 시각. 정확하다 */
  GATEWAY,

  /** 서버 수신 시각에서 부팅별 최소 전송 지연으로 추정. 그 지연만큼 늦을 수 있다 */
  SERVER;

  /** payload 에 쓰는 값(gateway, server) */
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }
}
