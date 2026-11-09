package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.AudioView;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse.FieldValueView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 차팅 이력 목록 한 페이지
 *
 * <ul>
 *   <li>확정·전송·복사된 초안까지 포함한 읽기 전용 목록
 *   <li>재생은 {@code audio.audioAssetId} 로 재생 URL 을 따로 발급
 * </ul>
 */
public record DraftHistoryResponse(
    List<Item> items,
    @Schema(description = "적용한 기간 시작(Asia/Seoul). 커서로 넘긴 페이지는 첫 페이지 기간") LocalDate from,
    @Schema(description = "적용한 기간 끝(Asia/Seoul, 포함)") LocalDate to,
    @Schema(nullable = true, description = "다음 페이지 커서. 마지막 페이지면 null") String nextCursor) {

  /** 이력 항목. 발화·근거·AI 참고본은 상세 조회로 봄 */
  public record Item(
      UUID draftId,
      UUID captureId,
      DraftStatus status,
      TemplateType templateType,
      @Schema(description = "구술 시각") Instant capturedAt,
      @Schema(description = "녹음한 간호사 staffId") String staffId,
      @Schema(nullable = true, description = "현재 지정 환자. 환자 미정이면 null") String emrPatientId,
      PatientMatchStatus patientMatchStatus,
      @Schema(nullable = true) Instant confirmedAt,
      @Schema(description = "간호사 작성본의 양식 순서 현재 값. 값이 없으면 null") List<FieldValueView> fields,
      @Schema(description = "원본 음성. READY 일 때만 available=true") AudioView audio) {}
}
