package com.ssafy.nightingale.charting.send;

import java.util.UUID;

/**
 * 초안이 SEND_UNKNOWN 이 됨(저장 여부를 몰라 수동 복사도 열지 않음). 상태를 바꾼 트랜잭션 안에서 발행. 알림 대상(해당 간호사 / 병동 관리자)이 정해지면
 * {@code @TransactionalEventListener} 로 받음
 *
 * @param attempt 마지막 시도 번호
 * @param sendError 마지막 실패 종류
 */
public record DraftSendUnknownEvent(UUID draftId, int attempt, String sendError) {}
