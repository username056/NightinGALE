package com.ssafy.nightingale.charting.send;

import java.util.UUID;

/** 간호사가 SEND_UNKNOWN 초안 다시 보내기를 요청함. 요청을 기록한 트랜잭션 안에서 발행, 커밋 뒤 worker 큐에 넣음 */
record DraftResendRequestedEvent(UUID draftId) {}
