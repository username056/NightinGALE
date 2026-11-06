package com.ssafy.nightingale.safety.dto;

import java.util.List;

/** 경보 목록 페이지. 응답 형태를 Spring Data 내부 Page 직렬화에 의존하지 않는다. */
public record AlertPageResponse(
    List<AlertSummaryResponse> items, int page, int size, long totalElements, int totalPages) {}
