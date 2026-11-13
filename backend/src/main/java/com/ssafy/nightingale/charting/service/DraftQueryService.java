package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationState;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.dto.CaptureDraftResponse;
import com.ssafy.nightingale.charting.dto.DraftHistoryResponse;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.AudioView;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse.FieldValueView;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftHistoryRepository;
import com.ssafy.nightingale.charting.repository.DraftHistoryRepository.Cursor;
import com.ssafy.nightingale.charting.repository.DraftHistoryRow;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.PatientDraftRow;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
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
 *   <li>이력: 확정·전송·복사까지 포함한 환자별·작성자별 읽기 전용 목록(커서 페이지)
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

  /**
   * 이력 노출 상태
   *
   * <ul>
   *   <li>조회 가능한 초안 상태를 명시적으로 나열. 확정 전 폐기는 draft 행을 삭제하므로 이 목록으로 제외하지 않음
   * </ul>
   */
  private static final List<DraftStatus> HISTORY_STATUSES =
      List.of(
          DraftStatus.DRAFT,
          DraftStatus.CONFIRMED,
          DraftStatus.SENDING,
          DraftStatus.SENT,
          DraftStatus.SEND_FAILED,
          DraftStatus.SEND_UNKNOWN,
          DraftStatus.COPIED);

  /** 이력 기본 기간. 오늘 포함 최근 7일 */
  public static final int HISTORY_DEFAULT_DAYS = 7;

  /** 이력 최대 기간(일). 넘으면 400 */
  public static final int HISTORY_MAX_DAYS = 31;

  /** 이력 페이지 크기 기본값·상한 */
  public static final int HISTORY_DEFAULT_SIZE = 50;

  public static final int HISTORY_MAX_SIZE = 100;

  private final CaptureRepository captureRepository;
  private final DraftRepository draftRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final DraftHistoryRepository draftHistoryRepository;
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

  /**
   * 차팅 이력(환자별·작성자별)
   *
   * <ul>
   *   <li>조건: 환자({@code emrPatientId})·작성자({@code staffId}) 중 하나 이상. 둘 다 주면 AND
   *   <li>환자 조건은 현재 지정 환자 기준, 환자 미정(REVIEW_REQUIRED) 제외. 작성자만이면 환자 미정도 포함
   *   <li>기간: 구술 시각의 Asia/Seoul 날짜 [from, to] 양끝 포함. 최대 31일
   *   <li>정렬: 구술 시각 최신순, 같으면 draftId. 다음 페이지는 nextCursor 로
   *   <li>커서에 첫 페이지 기간을 담아 다음 페이지는 그 기간을 그대로 씀(넘기는 중 자정이 지나도 범위 고정)
   *   <li>커서에 조건(환자·작성자) 해시를 담아 다음 페이지에서 조건이 바뀌면 400(중간부터 읽어 앞부분이 빠지는 것 방지)
   *   <li>항목: 간호사 작성본 현재 값과 음성 정보. 발화·근거·AI 참고본 미포함
   * </ul>
   */
  public DraftHistoryResponse findHistory(
      String emrPatientId, String staffId, LocalDate from, LocalDate to, String cursor, int size) {
    PageToken token = cursor == null ? null : decodeCursor(cursor);
    String filter = filterKey(emrPatientId, staffId);
    if (token != null && !token.filter().equals(filter)) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, Map.of("cursor", "조건(emrPatientId·mine)이 첫 페이지와 다름"));
    }
    if (token != null) {
      from = token.from();
      to = token.to();
    }
    if (emrPatientId == null && staffId == null) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, Map.of("emrPatientId", "emrPatientId 또는 mine=true 필요"));
    }
    if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) + 1 > HISTORY_MAX_DAYS) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST,
          Map.of("from", "from <= to, 최대 " + HISTORY_MAX_DAYS + "일"));
    }
    if (size < 1 || size > HISTORY_MAX_SIZE) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, Map.of("size", "1~" + HISTORY_MAX_SIZE));
    }
    // - 한 건 더 읽어 다음 페이지 유무 판단
    List<DraftHistoryRow> rows =
        draftHistoryRepository.find(
            emrPatientId,
            staffId,
            HISTORY_STATUSES,
            from.atStartOfDay(HOSPITAL_ZONE).toInstant(),
            to.plusDays(1).atStartOfDay(HOSPITAL_ZONE).toInstant(),
            token == null ? null : token.position(),
            size + 1);
    boolean hasNext = rows.size() > size;
    List<DraftHistoryRow> page = hasNext ? rows.subList(0, size) : rows;
    if (page.isEmpty()) {
      return new DraftHistoryResponse(List.of(), from, to, null);
    }

    List<UUID> draftIds = page.stream().map(DraftHistoryRow::draftId).toList();
    Map<UUID, Map<String, String>> valuesByDraft = new HashMap<>();
    for (DraftField field : draftFieldRepository.findByDraftIdIn(draftIds)) {
      valuesByDraft
          .computeIfAbsent(field.getDraftId(), id -> new HashMap<>())
          .put(field.getFieldKey(), field.getValue());
    }
    List<DraftHistoryResponse.Item> items =
        page.stream()
            .map(row -> historyItem(row, valuesByDraft.getOrDefault(row.draftId(), Map.of())))
            .toList();
    DraftHistoryRow last = page.get(page.size() - 1);
    String nextCursor =
        hasNext
            ? encodeCursor(
                new PageToken(from, to, filter, new Cursor(last.capturedAt(), last.draftId())))
            : null;
    return new DraftHistoryResponse(items, from, to, nextCursor);
  }

  private DraftHistoryResponse.Item historyItem(DraftHistoryRow row, Map<String, String> values) {
    List<FieldValueView> fields =
        templateCatalog.get(row.templateType()).fields().stream()
            .map(definition -> new FieldValueView(definition.key(), values.get(definition.key())))
            .toList();
    return new DraftHistoryResponse.Item(
        row.draftId(),
        row.captureId(),
        row.status(),
        row.templateType(),
        row.capturedAt(),
        row.staffId(),
        row.emrPatientId(),
        row.patientMatchStatus(),
        row.confirmedAt(),
        fields,
        new AudioView(
            row.audioAssetId(),
            row.audioStatus() == AudioAssetStatus.READY,
            row.audioDurationMs()));
  }

  /** 커서 내용. 첫 페이지 기간·조건 해시와 마지막 항목 위치 */
  record PageToken(LocalDate from, LocalDate to, String filter, Cursor position) {}

  /**
   * 조건(환자·작성자) 해시. SHA-256 앞 16자(base64url)
   *
   * <ul>
   *   <li>커서가 URL 에 실려 로그에 남으므로 환자 ID 를 그대로 넣지 않음
   * </ul>
   */
  static String filterKey(String emrPatientId, String staffId) {
    // - 구분자 NUL: 환자 ID·사번에 들어갈 수 없는 문자
    String raw =
        (emrPatientId == null ? "" : emrPatientId) + "\0" + (staffId == null ? "" : staffId);
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 없음", e);
    }
  }

  /**
   * 커서 = base64url("from|to|조건 해시|구술 시각 ISO|draftId")
   *
   * <ul>
   *   <li>클라이언트는 내용을 해석하지 않고 그대로 돌려줌
   * </ul>
   */
  static String encodeCursor(PageToken token) {
    String raw =
        token.from()
            + "|"
            + token.to()
            + "|"
            + token.filter()
            + "|"
            + token.position().capturedAt()
            + "|"
            + token.position().draftId();
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  /** 형식이 틀린 커서는 500 대신 400 */
  static PageToken decodeCursor(String cursor) {
    try {
      String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      String[] parts = raw.split("\\|", -1);
      if (parts.length != 5) {
        throw new IllegalArgumentException("커서 형식 오류");
      }
      Cursor position = new Cursor(Instant.parse(parts[3]), UUID.fromString(parts[4]));
      return new PageToken(
          LocalDate.parse(parts[0]), LocalDate.parse(parts[1]), parts[2], position);
    } catch (IllegalArgumentException | DateTimeParseException e) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of("cursor", cursor));
    }
  }

  /** AI 참고값. 양식이 정해 주는 값(낙상 후속 Focus)이 있으면 그것 */
  private String aiValue(
      PatientDraftRow row,
      Map<String, String> aiValues,
      TemplateCatalog.FieldDefinition definition) {
    String preset = templateCatalog.aiPreset(row.templateType(), definition.key());
    return preset != null ? preset : aiValues.get(definition.key());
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
            .map(
                definition ->
                    new FieldValueView(definition.key(), aiValue(row, aiValues, definition)))
            .toList(),
        row.generationRevision());
  }
}
