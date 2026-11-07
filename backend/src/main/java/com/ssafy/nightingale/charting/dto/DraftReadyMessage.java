package com.ssafy.nightingale.charting.dto;

import java.util.UUID;

/** {@code charting.draft.ready} payload. ID 만 담음(발화 원문·환자 이름 없음) */
public record DraftReadyMessage(UUID draftId, String emrPatientId) {}
