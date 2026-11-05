package com.ssafy.nightingale.charting.ai;

import java.util.List;

/** FDAR 필드 키. TemplateCatalog 의 FOCUS_DAR 필드 키와 같은 값 */
public final class FdarFieldKeys {

  public static final String FOCUS = "focus";
  public static final String DATA = "data";
  public static final String ACTION = "action";
  public static final String RESPONSE = "response";

  /** 템플릿 표시 순서 */
  public static final List<String> ALL = List.of(FOCUS, DATA, ACTION, RESPONSE);

  private FdarFieldKeys() {}
}
