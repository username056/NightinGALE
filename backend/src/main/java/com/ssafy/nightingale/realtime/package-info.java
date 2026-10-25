/**
 * 실시간 전달. 대시보드·앱이 {@code ws://.../ws/wards/{wardId}} 로 연결하면 그 병동의 위치·경보·업무 변경을 {@link
 * com.ssafy.nightingale.realtime.Envelope} 로 밀어 준다.
 *
 * <p>클라이언트 → 서버 입력(경보 수락, 확인 결과 등)은 WebSocket 이 아니라 REST API 로 받는다(프로젝트 계획서 7.6). 대시보드는 연결이 끊기면
 * {@code GET /api/wards/{id}/snapshot} 으로 현재 상태를 다시 받고 재연결한다.
 */
package com.ssafy.nightingale.realtime;
