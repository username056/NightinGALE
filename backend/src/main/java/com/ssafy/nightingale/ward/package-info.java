/**
 * 병동과 공간 설정. 도면(이미지·축척·원점), 구역 다각형(입원실·복도·화장실·출입문 접근), 경계선, 앵커·센서 배치 좌표, 관리자 조정값(접근 반경·히스테리시스·야간
 * 시간대·패턴 민감도·침상 반경).
 *
 * <p>좌표계는 UWB 개발 계획서 7.1 의 병동 공통 좌표(m)를 따르고, 설정을 바꾸면 {@code config_version} 을 올린다. {@code
 * tools/uwb_sim/layouts/*.json} 과 같은 구조로 맞춘다. 대시보드 초기 로드 {@code GET /api/wards/{id}/snapshot} 도 여기.
 */
package com.ssafy.nightingale.ward;
