package com.ssafy.nightingale.charting.repository;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateType;
import java.time.Instant;
import java.util.UUID;

/** 환자별 초안 목록 쿼리 한 행. 필드 값은 별도 조회로 채움 */
public record PatientDraftRow(
    UUID draftId,
    UUID captureId,
    int version,
    DraftStatus status,
    Instant confirmedAt,
    TemplateType templateType,
    Instant capturedAt,
    PatientMatchStatus patientMatchStatus,
    GenerationOutcome generationOutcome,
    Instant nextGenerationAt,
    int generationRevision) {}
