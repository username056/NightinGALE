/**
 * 위치 수신. 위치 계산(시각 정렬·삼변측량·구역 판정)은 같은 서버에서 도는 위치 팀 프로그램이 하고, 결과를 {@code POST /api/positions}(UWB 개발
 * 계획서 6.2 형식, {@code X-Service-Key})로 보낸다. 여기서는 받은 위치를 저장하고, 태그를 환자로 바꿔 실시간 통로로 보내고({@code
 * position.updated}), 측정이 끊기면 3초 stale·30초 unknown 으로 감시 공백을 판단한다.
 *
 * <p>개발·시연용 가짜 위치는 같은 형식으로 {@code POST /api/dev/positions}(local 전용)에 넣는다. 하드웨어 없는 검증은 {@code
 * tools/uwb_sim} 으로 한다.
 */
package com.ssafy.nightingale.positioning;
