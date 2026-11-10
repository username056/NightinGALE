/**
 * 이상행동 판정 결과 표시(BHV-03)와 패턴 변화 경보 연결(BHV-02). 판정 한 건({@link
 * com.ssafy.nightingale.pattern.dto.PatternFinding})을 환자·항목별 최신 1건으로 메모리에 두고({@link
 * com.ssafy.nightingale.pattern.service.PatternStates}), 환자 병동의 실시간 통로로 {@code pattern.detected} 를
 * 보낸다({@link com.ssafy.nightingale.pattern.service.PatternService}). 스냅샷(API-04)의 {@code patterns}
 * 가 같은 메모리를 읽는다. 감시 상태({@code positioning.MonitoringStates}·{@code monitoring.changed})와 같은 틀이다.
 *
 * <p>여기서는 판정하지 않는다. 판정(위치 이력 하루 집계, 14일 기준선, watch·change·recovered)은 이상행동 판정 모듈이 하고, 그 모듈 연결은 판정
 * 코드가 dev 에 들어온 뒤 붙인다. change 판정은 경보 모듈의 경보 입구로 BEHAVIOR 경보를 만든다({@link
 * com.ssafy.nightingale.pattern.service.PatternAlertRaiser}). 경보의 확인·종료는 경보 모듈이 맡는다. 그동안 시연·시험은 개발용
 * 입구({@code dev.DevPatternController}, {@code POST /api/internal/dev/patterns})로 판정을 넣는다. 두 입구 모두
 * {@link com.ssafy.nightingale.pattern.service.PatternService#accept} 하나를 거친다.
 *
 * <p>메모리에만 두므로 서버가 재시작하면 비어 있다. 판정은 하루 한 번이라 다음 판정 때 다시 채워진다.
 */
package com.ssafy.nightingale.pattern;
