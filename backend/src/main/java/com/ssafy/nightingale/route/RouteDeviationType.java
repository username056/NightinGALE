package com.ssafy.nightingale.route;

import java.util.Arrays;
import java.util.Optional;

/** 평소와 어떻게 다른지({@code route_judgment.deviation_type}). GMS 가 이 다섯 가지 중에서만 고른다. */
public enum RouteDeviationType {
  NEW_DESTINATION("new_destination", "평소 가지 않던 곳에 도착"),
  DETOUR("detour", "평소와 다른 길로 돌아감"),
  BACK_AND_FORTH("back_and_forth", "가다가 되돌아오기를 반복"),
  UNUSUAL_TIME("unusual_time", "평소 그 시간대에 하지 않던 이동"),
  DIRECTION_CHANGE("direction_change", "가던 방향에서 중간에 틀어짐");

  private final String code;
  private final String label;

  RouteDeviationType(String code, String label) {
    this.code = code;
    this.label = label;
  }

  public String code() {
    return code;
  }

  /** 화면·기본 문구에 쓰는 이름 */
  public String label() {
    return label;
  }

  /** DB 값 → 종류. null 이면 빈 값 */
  public static Optional<RouteDeviationType> ofCode(String code) {
    return Arrays.stream(values()).filter(v -> v.code.equals(code)).findFirst();
  }

  /** GMS 가 낸 이름(대문자, 예: NEW_DESTINATION) → 종류. 모르는 이름이면 빈 값 */
  public static Optional<RouteDeviationType> ofModelName(String name) {
    if (name == null) {
      return Optional.empty();
    }
    return Arrays.stream(values()).filter(v -> v.name().equals(name.strip())).findFirst();
  }
}
