package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code charting.capture.progress} payload. 방문(=녹음) 하나의 처리 단계. 발화 원문은 담지 않는다.
 *
 * @param stage UPLOADED(서버 접수) · TRANSCRIBING(받아 적는 중) · ASSIGNING(화자 정리) · DRAFTING(초안 작성 중) ·
 *     NO_SPEECH · FAILED
 * @param captureId DRAFTING 부터. 웹은 binding.needed 의 dictationId 와 맞춰 줄을 닫는다
 */
public record CaptureProgressMessage(
    UUID visitId,
    @Schema(nullable = true) String emrPatientId,
    @Schema(example = "TRANSCRIBING") String stage,
    @Schema(nullable = true) UUID captureId,
    @Schema(nullable = true) String message,
    Instant at) {}
