package com.ssafy.nightingale.safety;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** 경보 유형. */
public enum AlertType {
  FALL,
  FALL_SUSPECT,

  /**
   * 이상행동 패턴 변화(웹 kind pattern_change). 2026-11-10 부터 새로 만들지 않는다(이상행동은 카드 문구만, 경보는 위험 구역 접근만). 그 전에
   * 개발용 입구로 만든 경보가 DB 에 남아 있을 수 있어, 읽을 때 오류가 나지 않게 값은 남겨 둔다
   */
  BEHAVIOR,

  /** 이탈 접근(위험 구역 출입문 접근 반경 안, 웹 kind exit_approach). approach 모듈이 만든다 */
  EXIT_APPROACH;

  /** 낙상 계열(FALL·FALL_SUSPECT). 낙상 후속 기록은 이 유형에만 붙는다 */
  public static final Set<AlertType> FALL_TYPES =
      Collections.unmodifiableSet(EnumSet.of(FALL, FALL_SUSPECT));

  public static boolean isFall(AlertType type) {
    return type != null && FALL_TYPES.contains(type);
  }

  /**
   * 이 유형의 경보가 현장 확인 결과로 받는 값인지. 낙상 계열은 FALL·NOT_FALL, 그 밖(위험 구역 접근·예전 패턴 변화)은 CHECKED 만. 서로의 값을 쓰지
   * 못하게 해 위험 구역 경보에 "낙상 아님"이, 낙상 경보에 "확인함"이 남지 않게 한다
   */
  public static boolean accepts(AlertType type, ConfirmResult result) {
    if (isFall(type)) {
      return result == ConfirmResult.FALL || result == ConfirmResult.NOT_FALL;
    }
    return result == ConfirmResult.CHECKED;
  }
}
