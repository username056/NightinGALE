/**
 * 병동과 공간 설정. 지도 범위, 구역 다각형(입원실·복도·화장실·출입문), 평면도(벽·문·창), 앵커 좌표 변환·실측 좌표, 침상·출입문·mmWave 배치 좌표, 관리자
 * 조정값(침상 반경·접근 반경·야간 시간대).
 *
 * <p>배치는 {@code layout_version} 한 행이 한 벌이고, 바꾸면 새 {@code configVersion} 을 만든다(이전 버전은 남김). 등록·조회 구조는
 * 웹·위치 서버가 같이 읽는 공통 도면 {@code frontend/src/mocks/data/lab-layout.json} 과 같다. 대시보드 초기 로드 {@code GET
 * /api/wards/{id}/snapshot} 도 여기.
 */
package com.ssafy.nightingale.ward;
