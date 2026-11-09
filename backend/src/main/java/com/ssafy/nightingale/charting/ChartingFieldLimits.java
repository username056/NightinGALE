package com.ssafy.nightingale.charting;

/** AI 추출, 초안 수정과 직접 작성 간호기록에 공통으로 적용하는 필드 길이 제한. */
public final class ChartingFieldLimits {

  public static final int FOCUS_MAX_LENGTH = 40;
  public static final int OTHER_MAX_LENGTH = 1000;

  private ChartingFieldLimits() {}

  public static int maxLength(String fieldKey) {
    return "focus".equals(fieldKey) ? FOCUS_MAX_LENGTH : OTHER_MAX_LENGTH;
  }

  public static boolean exceeds(String fieldKey, String value) {
    return value != null && value.length() > maxLength(fieldKey);
  }
}
