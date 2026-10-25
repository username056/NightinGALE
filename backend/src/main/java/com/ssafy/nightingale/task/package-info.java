/**
 * 미처리 업무. {@code Task}(환자, 내용, 기한, 담당자, 완료 여부), 할 일 규칙에 따른 생성(예: 서면 동의서 미수령 → 업무 생성), 기한 15 분 전·경과
 * 알림, 완료 처리({@code /api/tasks/{id}/complete}). SBAR 의 R 과 대시보드 미처리 패널의 데이터 원천.
 */
package com.ssafy.nightingale.task;
