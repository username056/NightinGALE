package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateType;
import java.time.Instant;
import java.util.UUID;

/** 차팅 이력 목록 쿼리 한 행. 필드 값은 별도 조회로 채움 */
public record DraftHistoryRow(
    UUID draftId,
    UUID captureId,
    DraftStatus status,
    TemplateType templateType,
    Instant capturedAt,
    String staffId,
    String emrPatientId,
    PatientMatchStatus patientMatchStatus,
    Instant confirmedAt,
    UUID audioAssetId,
    AudioAssetStatus audioStatus,
    Long audioDurationMs) {}
