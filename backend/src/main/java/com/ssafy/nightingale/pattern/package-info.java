/**
 * 이상행동 판정 결과 표시(BHV-03). 판정 한 건({@link com.ssafy.nightingale.pattern.dto.PatternFinding})을 환자·항목별
 * 최신 1건으로 메모리에 두고({@link com.ssafy.nightingale.pattern.service.PatternStates}), 환자 병동의 실시간 통로로
 * {@code pattern.detected} 를 보낸다({@link com.ssafy.nightingale.pattern.service.PatternService}).
 * 스냅샷(API-04)의 {@code patterns} 가 같은 메모리를 읽는다. 감시 상태({@code positioning.MonitoringStates}·{@code
 * monitoring.changed})와 같은 틀이다.
 *
 * <p>여기서는 판정하지 않는다. 판정(위치 이력 하루 집계, 14일 기준선, watch·change·recovered)은 이상행동 판정 모듈({@code behavior})이
 * 하고, 그 모듈이 발행하는 {@code behavior.PatternJudgedEvent} 를 {@link
 * com.ssafy.nightingale.pattern.service.BehaviorJudgmentListener} 가 받아 넘긴다. 시연·시험은 개발용 입구({@code
 * dev.DevPatternController}, {@code POST /api/internal/dev/patterns})로 판정을 바로 넣을 수도 있다. 두 입구 모두
 * {@link com.ssafy.nightingale.pattern.service.PatternService#accept} 하나를 거친다.
 *
 * <p>판정은 경보를 만들지 않는다. 변화(change)도 카드 문구로만 보인다(2026-11-10 결정: 경보는 위험 구역 접근만, {@code approach} 패키지).
 *
 * <p>메모리에만 두므로 서버가 재시작하면 비어 있다. 판정은 하루 한 번이라 다음 판정 때 다시 채워진다.
 */
package com.ssafy.nightingale.pattern;
