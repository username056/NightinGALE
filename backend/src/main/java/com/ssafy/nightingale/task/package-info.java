/**
 * 미처리 업무. {@code Task}(환자, 내용, 기한, 담당자, 완료 여부), 할 일 규칙에 따른 생성(예: 서면 동의서 미수령 → 업무 생성), 기한 15 분 전·경과
 * 알림, 완료 처리({@code /api/tasks/{id}/complete}). SBAR 의 R 과 대시보드 미처리 패널의 데이터 원천.
 *
 * <p>지금 있는 것: 병동 미처리 목록 {@code GET /api/wards/{wardId}/pending}(S15P31C101-593). 경보·차팅 서비스에서 모아 보여
 * 줌
 */
package com.ssafy.nightingale.task;
