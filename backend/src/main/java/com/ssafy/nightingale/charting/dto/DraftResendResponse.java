package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * 다시 보내기 요청 접수 결과(202). 전송 결과는 초안 조회의 {@code status} 로 확인
 *
 * @param status 접수 시점 상태. 항상 SEND_UNKNOWN(worker 가 선점하면 SENDING)
 * @param resendRequestedAt 대기 중인 요청 시각. 이미 대기 요청이 있었으면 그 요청의 시각
 * @param resendRequestedBy 대기 중인 요청을 남긴 간호사 staffId
 */
public record DraftResendResponse(
    UUID draftId, DraftStatus status, Instant resendRequestedAt, String resendRequestedBy) {}
