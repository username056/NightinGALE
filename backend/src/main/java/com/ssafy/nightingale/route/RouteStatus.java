package com.ssafy.nightingale.route;

import java.util.Arrays;

/** 경로 판정 상태({@code route_judgment.status}). */
public enum RouteStatus {
  /** 평소 기록이 모자라 판정하지 않음 */
  LEARNING("learning"),
  /** 평소 경로와 같아 GMS 를 부르지 않음 */
  ROUTINE("routine"),
  /** GMS: 평소와 다르지 않음 */
  SAME("same"),
  /** GMS: 평소와 다름(AI 추정) */
  DIFFERENT("different"),
  /** GMS 가 꺼져 있거나 하루 한도를 넘어 묻지 않음 */
  SKIPPED("skipped"),
  /** GMS 호출이 모두 실패함 */
  FAILED("failed");

  private final String code;

  RouteStatus(String code) {
    this.code = code;
  }

  public String code() {
    return code;
  }

  public static RouteStatus of(String code) {
    return Arrays.stream(values())
        .filter(v -> v.code.equals(code))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("unknown route status: " + code));
  }
}
