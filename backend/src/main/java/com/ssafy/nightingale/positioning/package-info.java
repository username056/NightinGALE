/**
 * 위치 수신(POS-02). 위치 계산(시각 정렬·삼변측량·구역 판정)은 같은 서버에서 도는 위치 팀 프로그램이 하고, 결과를 MQTT 토픽 {@code
 * nightingale/positions}(UWB 개발 계획서 6.2 형식, 한 건 또는 배열)로 보낸다. 여기서는 받은 위치를 태그별 마지막 위치로 메모리에만
 * 두고({@link com.ssafy.nightingale.positioning.LivePositions}), 태그를 환자로 바꿔 실시간 통로로 보내고({@code
 * position.updated}, 태그당 초당 2회), 측정이 끊기면 수신 시각 기준 3초 stale·30초 unknown 으로 바꿔 보낸다({@link
 * com.ssafy.nightingale.positioning.PositionStateMonitor}). 위치 이력은 이상 탐지 설계가 정해지면 저장한다.
 *
 * <p>감시 공백(POS-07): 메모리에 명단이 있는 병동의 입원 환자마다 1초에 한 번 감시 중/안 됨(위치 unknown·태그 미연결)을 다시 판단해, 바뀐 환자만
 * {@code monitoring.changed} 로 보낸다({@link com.ssafy.nightingale.positioning.MonitoringMonitor}).
 * 마지막 상태는 {@link com.ssafy.nightingale.positioning.MonitoringStates} 에 두고 스냅샷·환자 한 명(API-07)이 읽는다.
 *
 * <p>개발·시연용 가짜 위치는 같은 형식으로 API-09({@code dev.DevPositionController}, {@code POST
 * /api/internal/dev/positions})에 넣으면 같은 처리를 거쳐 {@code replay=true} 로 나간다. 하드웨어 없는 검증은 {@code
 * tools/uwb_sim} 으로 한다.
 */
package com.ssafy.nightingale.positioning;
