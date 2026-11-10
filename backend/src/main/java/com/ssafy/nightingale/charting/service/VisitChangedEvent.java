package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.dto.VisitPayload;

/** 방문이 시작·종료됐다는 커밋 후 알림 신호. 병동 코드가 없으면 보내지 않는다 */
public record VisitChangedEvent(String wardId, VisitPayload payload) {}
