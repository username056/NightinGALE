package com.ssafy.nightingale.route;

import java.time.LocalTime;

/** 주간·야간. 병동 배치 설정의 야간 시간(기본 22:00~06:00)으로 나눈다. */
public enum TimeSlot {
  DAY("day"),
  NIGHT("night");

  private final String code;

  TimeSlot(String code) {
    this.code = code;
  }

  public String code() {
    return code;
  }

  public static TimeSlot of(String code) {
    return NIGHT.code.equals(code) ? NIGHT : DAY;
  }

  /**
   * 그 시각이 야간인지. 시작이 끝보다 늦으면(22:00~06:00) 자정을 넘는 구간으로 본다.
   *
   * @param nightStart 야간 시작(포함)
   * @param nightEnd 야간 끝(제외)
   */
  public static TimeSlot at(LocalTime time, LocalTime nightStart, LocalTime nightEnd) {
    boolean night;
    if (nightStart.isBefore(nightEnd)) {
      night = !time.isBefore(nightStart) && time.isBefore(nightEnd);
    } else {
      night = !time.isBefore(nightStart) || time.isBefore(nightEnd);
    }
    return night ? NIGHT : DAY;
  }
}
