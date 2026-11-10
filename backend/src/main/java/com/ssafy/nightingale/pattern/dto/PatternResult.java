package com.ssafy.nightingale.pattern.dto;

/**
 * 판정 한 건을 받은 결과.
 *
 * @param outcome 판정을 메모리에 두고 보냈는지
 * @param alert BEHAVIOR 경보를 올렸는지
 */
public record PatternResult(PatternOutcome outcome, PatternAlertOutcome alert) {

  /** 판정을 버려 경보도 없는 결과 */
  public static PatternResult dropped(PatternOutcome outcome) {
    return new PatternResult(outcome, PatternAlertOutcome.NONE);
  }
}
