package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.DraftWarningCode;
import com.ssafy.nightingale.charting.FieldSource;
import com.ssafy.nightingale.charting.GenerationState;
import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.TemplateType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 프론트 검토 화면 한 번의 조회에 필요한 조합 응답. DB 조인은 백엔드가 끝내서 돌려준다. */
public record DraftReviewResponse(
    UUID draftId,
    UUID captureId,
    @Schema(description = "녹음한 간호사 staffId. 앱이 내 녹음만 거를 때 사용") String staffId,
    int version,
    DraftStatus status,
    TemplateType templateType,
    @Schema(nullable = true, description = "FALL_FOLLOWUP 이면 연결된 낙상 경보 ID. ROUNDING 은 null")
        UUID alertId,
    @Schema(nullable = true) Instant confirmedAt,
    @Schema(nullable = true) String confirmedBy,
    @Schema(nullable = true) Instant copiedAt,
    @Schema(nullable = true) String copiedBy,
    PatientMatchView patientMatch,
    @Schema(nullable = true) AudioView audio,
    List<UtteranceView> utterances,
    @Schema(description = "간호사 작성본(오른쪽). 최초 생성 시 모든 값은 null") List<FieldView> fields,
    List<WarningView> warnings,
    @Schema(nullable = true, description = "EMR 입력용 복사 텍스트. SEND_FAILED·COPIED만 값이 있음")
        String copyText,
    @Schema(description = "READY, WAITING_PATIENT, GENERATING, FAILED")
        GenerationState generationState,
    @Schema(description = "읽기 전용 AI 참고본(왼쪽). 근거는 여기에만 포함") List<FieldView> aiFields,
    @Schema(description = "AI 참고본 revision. 간호사 편집용 version과 독립") int generationRevision) {

  /**
   * 원본 음성 메타데이터
   *
   * @param durationMs 길이(ms). 접수된 음성은 READY 라 항상 있음, 모르는 경우 0 대신 null
   */
  public record AudioView(
      UUID audioAssetId, boolean available, @Schema(nullable = true) Long durationMs) {}

  public record PatientMatchView(
      PatientMatchStatus status,
      @Schema(nullable = true) PatientMatchMethod method,
      @Schema(nullable = true) String patientId,
      @Schema(nullable = true) String reason,
      List<PatientCandidateView> candidates) {}

  public record PatientCandidateView(
      String tagId,
      @Schema(nullable = true) String patientId,
      @Schema(nullable = true) String displayName,
      @Schema(nullable = true) String roomName,
      @Schema(nullable = true) Integer bedNo) {}

  public record UtteranceView(
      UUID utteranceId,
      int sequence,
      String speakerLabel,
      Speaker speaker,
      long startMs,
      long endMs,
      String text,
      @Schema(nullable = true) Double confidence,
      List<AnnotationView> annotations) {}

  public record AnnotationView(
      @Schema(description = "주석 종류. 값 목록은 GMS 사실 추출 결과 형식과 함께 후속 확정한다") String type,
      String value,
      int startOffset,
      int endOffset) {}

  public record FieldView(
      String fieldKey,
      String label,
      @Schema(nullable = true) String value,
      boolean required,
      @Schema(nullable = true, description = "값의 출처. 아직 값이 없는 필드는 null") FieldSource source,
      List<FieldEvidenceView> evidence) {}

  public record WarningView(
      DraftWarningCode code,
      @Schema(nullable = true) String fieldKey,
      @Schema(nullable = true) String name) {}

  /** 필드 값의 근거 발화와 실제로 재생할 원본 음성 구간. */
  public record FieldEvidenceView(UUID utteranceId, long startMs, long endMs) {}
}
