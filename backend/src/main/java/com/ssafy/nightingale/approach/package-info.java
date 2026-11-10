/**
 * 위험 구역 접근·진입 경보(이탈 접근, 웹 kind {@code exit_approach}). 메모리의 태그별 마지막 위치({@code
 * positioning.LivePositions})를 1초마다 읽어, 공통 도면의 위험 구역(관계자 외 출입 금지 {@code staff-only}, 비상계단 {@code
 * exit})에 대해 두 가지를 따로 판정한다.
 *
 * <ul>
 *   <li>접근: 출입문에서 접근 반경(배치 설정 {@code approachRadiusM}, 기본 3 m) 안에 연속 2초 이상. 에피소드당 1회
 *   <li>진입: 구역 안에 연속 2초 이상. 접근 에피소드가 이어지는 중이어도 따로 1회. 같은 틱에 둘 다 되면 진입만 낸다
 *   <li>재경보: 반경(또는 구역)을 벗어나 30초가 지나야 새 에피소드. 그 전에 돌아오면 같은 에피소드라 조용하다
 * </ul>
 *
 * 경보는 {@code safety.AlertService} 로 {@code EXIT_APPROACH} 를 만들고 {@code payload.kind}({@code
 * approach}/{@code entry})로 구분한다. 낙상 경보와 같은 길(저장·{@code safety.event.created}·현장 확인)을 탄다.
 *
 * <pre>
 * LivePositions.snapshot() ─1초─▶ ApproachMonitor ─▶ RestrictedGeometry(배치의 구역·문) ─▶ ApproachTracker×2(접근·진입, 연속 2초·재경보 30초)
 *                                                                                         └─▶ ApproachAlertWriter → AlertService.createAlert(EXIT_APPROACH)
 * </pre>
 *
 * <p>기존 코드(수신·배치·경보 서비스)는 읽기와 호출만 한다. 설정은 {@code nightingale.approach.*}({@code
 * ApproachProperties}, application.yaml 에는 없음). 위험 구역 접근 반경 3 m 는 배치 설정값(S15P31C101-273)이고 계획서·대시보드
 * 문구("출입문 3m 안 접근")와 같다.
 */
package com.ssafy.nightingale.approach;
