package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * 서버 처리 접수 작업 상태. ACCEPTED 가 되면 captureId 로 기존 흐름(GET /api/captures/{id}/draft)을 이어 간다.
 *
 * @param status PROCESSING(처리 중) · ACCEPTED(접수됨) · NO_SPEECH(말소리 없음, 접수 안 함) · FAILED(errorCode 참고)
 */
public record ServerCaptureJobResponse(
    UUID jobId,
    @Schema(example = "PROCESSING") String status,
    @Schema(nullable = true) UUID captureId,
    @Schema(description = "FAILED 일 때 오류 코드(/api/captures 와 같은 값)", nullable = true)
        String errorCode,
    @Schema(nullable = true) String message,
    @Schema(description = "ACCEPTED 일 때 서버가 만든 발화") List<UtteranceDto> utterances,
    @Schema(description = "역할을 휴리스틱으로 정함") boolean lowConfidence) {}
