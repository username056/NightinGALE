package com.ssafy.nightingale.pattern.service;

import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import java.util.Locale;

/**
 * 카드·경보 배너에 보일 판정 문구 한 줄을 만든다. 한 곳에서 만들어 {@code pattern.detected} 의 {@code summary} 와 경보 근거에 같은 문장을
 * 쓰게 한다.
 *
 * <ul>
 *   <li>watch·change: {@code "보행 속도 0.92 → 0.71 m/s, 3일째"}. 평소 값이 없으면 {@code "보행 속도 0.71 m/s, 1일째"}
 *   <li>recovered: {@code "보행 속도 회복"}
 * </ul>
 *
 * <p>숫자는 m/s 면 소수 둘째 자리, 그 밖의 단위는 두 값 중 큰 쪽이 10 미만이면 소수 첫째 자리(회전 반경 3.1 m), 10 이상이면 정수(총 이동 거리 420
 * m)로 쓴다. 한 문장의 두 숫자는 같은 자릿수다.
 */
public final class PatternSummary {

  private PatternSummary() {}

  /** 항목의 기본 이름(보행 속도·활동 반경)으로 만든다 */
  public static String of(
      PatternItem item,
      PatternLevel level,
      Double baseline,
      double current,
      String unit,
      int days) {
    return of(item.label(), level, baseline, current, unit, days);
  }

  /**
   * 이름을 직접 정해 만든다. 활동 반경 판정에서 걸린 값(총 이동 거리·회전 반경·연속 보행 거리)을 이름으로 보일 때 쓴다.
   *
   * @param label 문장 맨 앞 이름
   */
  public static String of(
      String label, PatternLevel level, Double baseline, double current, String unit, int days) {
    if (level == PatternLevel.RECOVERED) {
      return label + " 회복";
    }
    String format = formatOf(unit, baseline, current);
    String values =
        baseline == null
            ? String.format(Locale.ROOT, format, current)
            : String.format(Locale.ROOT, format, baseline)
                + " → "
                + String.format(Locale.ROOT, format, current);
    return label + " " + values + " " + unit + ", " + days + "일째";
  }

  private static String formatOf(String unit, Double baseline, double current) {
    if ("m/s".equals(unit)) {
      return "%.2f";
    }
    double largest = Math.max(Math.abs(current), baseline == null ? 0 : Math.abs(baseline));
    return largest < 10 ? "%.1f" : "%.0f";
  }
}
