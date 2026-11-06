package com.ssafy.nightingale.charting.service;

import java.util.UUID;

/** 확정 커밋 후 #332 EMR 전송이 받을 신호. */
public record DraftConfirmedEvent(UUID draftId) {}
