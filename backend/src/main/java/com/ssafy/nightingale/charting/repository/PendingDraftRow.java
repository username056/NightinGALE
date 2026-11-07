package com.ssafy.nightingale.charting.repository;

import java.time.Instant;
import java.util.UUID;

/** 미처리 목록 쿼리 한 행(S15P31C101-593) */
public record PendingDraftRow(
    UUID draftId,
    UUID captureId,
    String emrPatientId,
    String staffId,
    Instant createdAt,
    Instant confirmedAt) {}
