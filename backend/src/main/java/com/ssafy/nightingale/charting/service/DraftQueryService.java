package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationState;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.dto.CaptureDraftResponse;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse.FieldValueView;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.PatientDraftRow;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차팅 초안 찾기 조회(S15P31C101-595)
 *
 * <ul>
 *   <li>Capture 기준: 접수 후 앱이 생성된 초안의 draftId 를 찾는 폴링 경로
 *   <li>환자·날짜 기준: 전송 완료(SENT)·수동 복사 완료(COPIED)를 제외한 작업 중 초안 목록
 *   <li>권한: NURSE 전체(작성자·병동 제한 없음). 초안 상세 조회와 같은 정책
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DraftQueryService {

  /** 날짜 기준 시간대. Capture 시각(UTC 저장)을 병원 현지 날짜로 자름 */
  public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Seoul");

  /** 목록 노출 상태. 자동 전송 완료(SENT)와 수동 복사 완료(COPIED)만 제외 */
  private static final List<DraftStatus> LISTED_STATUSES =
      List.of(
          DraftStatus.DRAFT,
          DraftStatus.CONFIRMED,
          DraftStatus.SENDING,
          DraftStatus.SEND_FAILED,
          DraftStatus.SEND_UNKNOWN);

  private final CaptureRepository captureRepository;
  private final DraftRepository draftRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final TemplateCatalog templateCatalog;

  /**
   * Capture 의 초안 ID
   *
   * <ul>
   *   <li>Capture 없음: 404
   *   <li>초안 생성 전·실패: draftId null(둘은 구분 안 함)
   *   <li>환자 미지정(REVIEW_REQUIRED) 초안도 반환
   * </ul>
   */
  public CaptureDraftResponse findByCapture(UUID captureId) {
    if (!captureRepository.existsById(captureId)) {
      throw new BusinessException(ErrorCode.CHARTING_CAPTURE_NOT_FOUND);
    }
    UUID draftId = draftRepository.findByCaptureId(captureId).map(Draft::getId).orElse(null);
    return new CaptureDraftResponse(captureId, draftId);
  }

  /**
   * 환자의 하루치 초안 목록
   *
   * <ul>
   *   <li>현재 지정 환자 기준. 수동 교정한 초안은 바뀐 환자 쪽에 나옴
   *   <li>환자 미지정 초안 제외(captureId 로 찾음)
   *   <li>없는 환자도 EMR 확인 없이 빈 목록
   *   <li>필드는 초안 수와 상관없이 한 번에 조회
   * </ul>
   */
  public List<DraftSummaryResponse> findByPatient(String emrPatientId, LocalDate date) {
    Instant from = date.atStartOfDay(HOSPITAL_ZONE).toInstant();
    Instant to = date.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant();
    List<PatientDraftRow> rows =
        draftRepository.findPatientDrafts(
            emrPatientId, PatientMatchStatus.MATCHED, LISTED_STATUSES, from, to);
    if (rows.isEmpty()) {
      return List.of();
    }

    Map<UUID, Map<String, String>> valuesByDraft = new HashMap<>();
    Map<UUID, Map<String, String>> aiValuesByDraft = new HashMap<>();
    for (DraftField field :
        draftFieldRepository.findByDraftIdIn(
            rows.stream().map(PatientDraftRow::draftId).toList())) {
      valuesByDraft
          .computeIfAbsent(field.getDraftId(), id -> new HashMap<>())
          .put(field.getFieldKey(), field.getValue());
      aiValuesByDraft
          .computeIfAbsent(field.getDraftId(), id -> new HashMap<>())
          .put(field.getFieldKey(), field.getInitialValue());
    }

    return rows.stream()
        .map(
            row ->
                summary(
                    row,
                    valuesByDraft.getOrDefault(row.draftId(), Map.of()),
                    aiValuesByDraft.getOrDefault(row.draftId(), Map.of())))
        .toList();
  }

  /** 양식 순서대로 필드 나열. 저장 안 된 필드는 null */
  private DraftSummaryResponse summary(
      PatientDraftRow row, Map<String, String> values, Map<String, String> aiValues) {
    List<FieldValueView> fields =
        templateCatalog.get(row.templateType()).fields().stream()
            .map(definition -> new FieldValueView(definition.key(), values.get(definition.key())))
            .toList();
    return new DraftSummaryResponse(
        row.draftId(),
        row.captureId(),
        row.version(),
        row.status(),
        row.templateType(),
        row.capturedAt(),
        row.confirmedAt(),
        fields,
        GenerationState.of(
            row.patientMatchStatus(),
            row.generationOutcome(),
            row.nextGenerationAt(),
            aiValues.values().stream().anyMatch(v -> v != null && !v.isBlank())),
        templateCatalog.get(row.templateType()).fields().stream()
            .map(definition -> new FieldValueView(definition.key(), aiValues.get(definition.key())))
            .toList(),
        row.generationRevision());
  }
}
