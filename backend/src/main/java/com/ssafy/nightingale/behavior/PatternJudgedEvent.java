package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternQuality;

/**
 * 이상행동 판정 이벤트. {@link BehaviorDailyJob} 이 판정(watch·change·recovered) 한 건마다 스프링 이벤트로 발행한다.
 *
 * <p>받는 쪽은 표시 모듈({@code pattern}, BHV-03)의 리스너다. {@code @EventListener} 로 받아 {@code
 * PatternService.accept(finding)} 에 넣으면 웹 카드({@code pattern.detected}, 스냅샷 {@code patterns})에 보인다.
 * 판정은 새벽 스케줄 작업에서 나오므로 트랜잭션이 없다 ({@code @TransactionalEventListener} 가 아니라 {@code @EventListener}).
 * 시연용 입구로 넣은 판정은 {@code replay=true}.
 *
 * <p>경보(alert)는 만들지 않는다(2026-11-09 결정: 알람이 아니라 대시보드 창으로 본다).
 *
 * @param finding 표시 모듈이 그대로 쓰는 판정 한 건. 문구({@code summary})까지 채워져 있다
 */
public record PatternJudgedEvent(PatternFinding finding) {

  static PatternJudgedEvent of(BehaviorFinding f, boolean replay) {
    return new PatternJudgedEvent(
        new PatternFinding(
            f.emrPatientId(),
            f.id() == null
                ? f.emrPatientId() + ":" + f.item().code() + ":" + f.day()
                : f.id().toString(),
            PatternItem.valueOf(f.item().name()),
            PatternLevel.valueOf(f.level().name()),
            f.baselineMean(),
            f.currentValue(),
            f.unit(),
            f.startedOn(),
            f.days(),
            PatternQuality.valueOf(f.quality().name()),
            f.day(),
            f.summary(),
            replay));
  }
}
