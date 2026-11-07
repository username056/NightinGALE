package com.ssafy.nightingale.task.dto;

import java.util.List;

/** 병동 미처리 목록. 순서: 확인 전 경보 → 환자 미정 → 검토 대기 → 복사 필요, 각각 최신순 */
public record PendingListResponse(List<PendingItemResponse> items) {}
