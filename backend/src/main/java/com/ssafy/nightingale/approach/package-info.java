/**
 * 위험 구역 접근 경보(이탈 접근, 웹 kind {@code exit_approach}). 메모리의 태그별 마지막 위치({@code
 * positioning.LivePositions})를 1초마다 읽어, 공통 도면의 위험 구역(관계자 외 출입 금지 {@code staff-only}, 비상계단 {@code
 * exit})의 출입문에서 접근 반경(배치 설정 {@code approachRadiusM}, 기본 3 m) 안에 연속 2초 이상 있거나 구역 안으로 들어가면 {@code
 * safety.AlertService} 로 {@code EXIT_APPROACH} 경보를 만든다. 낙상 경보와 같은 길(저장·{@code
 * safety.event.created}·현장 확인)을 탄다.
 *
 * <pre>
 * LivePositions.snapshot() ─1초─▶ ApproachMonitor ─▶ RestrictedGeometry(배치의 구역·문) ─▶ ApproachTracker(연속 2초·재경보 120초)
 *                                                                                         └─▶ ApproachAlertWriter → AlertService.createAlert(EXIT_APPROACH)
 * </pre>
 *
 * <p>기존 코드(수신·배치·경보 서비스)는 읽기와 호출만 한다. 설정은 {@code nightingale.approach.*}({@code
 * ApproachProperties}, application.yaml 에는 없음). 위험 구역 접근 반경 3 m 는 배치 설정값(S15P31C101-273)이고 계획서·대시보드
 * 문구("출입문 3m 안 접근")와 같다.
 */
package com.ssafy.nightingale.approach;
