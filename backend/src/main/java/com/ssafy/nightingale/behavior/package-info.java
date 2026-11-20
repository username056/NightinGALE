/**
 * 이상행동 탐지(S15P31C101-453): 보행 속도 저하 · 활동 반경·총 이동 거리 감소. 설계는 {@code
 * docs/이상행동/2_보행속도저하/이상행동_설계_보행속도_활동반경.md}.
 *
 * <pre>
 * 파이썬 위치 서버 ──(x, y, zone, t) MQTT──▶ positioning.PositionIngestService
 *                                              └─ PositionLogWriter   → position_log (이동 1 Hz, 정지 0.1 Hz, 30일)
 *                                       02:00  BehaviorDailyJob
 *                                              ├─ MobilityAggregator → daily_mobility (하루 지표)
 *                                              ├─ BaselineEvaluator  → behavior_finding (직전 14일 기준선, R1~R4)
 *                                              └─ PatternJudgedEvent(스프링 이벤트) → pattern 모듈 리스너 → 웹 카드(경보 없음)
 * </pre>
 *
 * <ul>
 *   <li>입력은 자바가 받는 위치뿐이다. 센서를 더 달지 않고, 위치 필터(점프 거부·칼만)는 파이썬 쪽에 있다.
 *   <li>판정 숫자는 전부 선행 연구 값이다(Skubic·Rantz 2015, Phillips 2017, Perera 2006, Bowen 2021, World Falls
 *       Guidelines 2022). 근거는 {@code docs/이상행동/2_보행속도저하/보행속도_활동반경_자료조사.md}.
 *   <li>진단명을 붙이지 않는다. 위치가 없는 날은 판정하지 않는다(측정 누락을 활동 감소로 읽지 않는다).
 *   <li>시연·개발은 {@code /api/internal/dev/behavior} 로 하루 집계를 과거 날짜에 넣고 판정을 돌린다.
 * </ul>
 */
package com.ssafy.nightingale.behavior;
