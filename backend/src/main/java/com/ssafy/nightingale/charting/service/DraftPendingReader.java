package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.PatientCandidateView;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.PendingDraftRow;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 미처리 목록(S15P31C101-593)의 차팅 항목
 *
 * <ul>
 *   <li>환자 미정: DRAFT + REVIEW_REQUIRED, 접수 간호사 병동 기준
 *   <li>검토 대기: DRAFT + MATCHED, 지정 환자가 그 병동 입원 환자이거나 접수 간호사 병동이 그 병동
 *   <li>복사 필요: SEND_FAILED(자동 전송 실패 확실, 수동 복사 열림). SEND_UNKNOWN 은 넣지 않음(초안 목록의 다시 보내기로 처리)
 *   <li>트랜잭션 없음: 후보 환자 이름은 EMR 명단에서 읽어서 DB 커넥션을 잡고 있지 않게
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DraftPendingReader {

  /** 환자 미정 항목에 보여 줄 구술 앞부분 길이 */
  static final int TEXT_PREVIEW_LENGTH = 80;

  private final DraftRepository draftRepository;
  private final CaptureRepository captureRepository;
  private final UtteranceRepository utteranceRepository;
  private final PatientCandidateResolver candidateResolver;

  /** 접수 간호사 병동의 환자 미정 초안. 최신순 */
  public List<BindingNeeded> bindingNeeded(String wardCode) {
    return draftRepository
        .findPendingByCaptureWard(wardCode, DraftStatus.DRAFT, PatientMatchStatus.REVIEW_REQUIRED)
        .stream()
        .map(this::toBindingNeeded)
        .toList();
  }

  /** 확정 전 초안: 지정 환자가 {@code patientIds} 에 있거나 접수 병동이 {@code wardCode}. 중복 없이 최신순 */
  public List<ReviewWaiting> reviewWaiting(String wardCode, Collection<String> patientIds) {
    Map<UUID, PendingDraftRow> rows = new LinkedHashMap<>();
    if (!patientIds.isEmpty()) {
      draftRepository
          .findPendingByPatients(patientIds, DraftStatus.DRAFT, PatientMatchStatus.MATCHED)
          .forEach(row -> rows.putIfAbsent(row.draftId(), row));
    }
    draftRepository
        .findPendingByCaptureWard(wardCode, DraftStatus.DRAFT, PatientMatchStatus.MATCHED)
        .forEach(row -> rows.putIfAbsent(row.draftId(), row));
    return rows.values().stream()
        .sorted(
            Comparator.comparing(PendingDraftRow::createdAt)
                .reversed()
                .thenComparing(PendingDraftRow::draftId))
        .map(
            row ->
                new ReviewWaiting(
                    row.draftId(), row.emrPatientId(), row.staffId(), row.createdAt()))
        .toList();
  }

  /** 지정 환자 기준 수동 복사가 필요한 초안. 확정 최신순 */
  public List<CopyNeeded> copyNeeded(Collection<String> patientIds) {
    if (patientIds.isEmpty()) {
      return List.of();
    }
    return draftRepository
        .findPendingByPatients(patientIds, DraftStatus.SEND_FAILED, PatientMatchStatus.MATCHED)
        .stream()
        .map(
            row ->
                new CopyNeeded(row.draftId(), row.emrPatientId(), row.staffId(), row.confirmedAt()))
        .sorted(Comparator.comparing(CopyNeeded::confirmedAt).reversed())
        .toList();
  }

  private BindingNeeded toBindingNeeded(PendingDraftRow row) {
    List<PatientCandidateView> candidates =
        captureRepository
            .findById(row.captureId())
            .map(candidateResolver::resolve)
            .orElse(List.of());
    return new BindingNeeded(
        row.captureId(),
        row.draftId(),
        row.staffId(),
        textPreview(row.captureId()),
        candidates,
        row.createdAt());
  }

  /** 발화를 순서대로 이어 앞부분만. 전체 대화는 초안 상세에서(같은 NURSE 권한) */
  private String textPreview(UUID captureId) {
    String text =
        utteranceRepository.findByCaptureIdOrderBySequence(captureId).stream()
            .map(Utterance::getText)
            .collect(Collectors.joining(" "));
    return text.length() <= TEXT_PREVIEW_LENGTH
        ? text
        : text.substring(0, TEXT_PREVIEW_LENGTH) + "…";
  }

  /**
   * @param captureId 웹의 dictationId
   * @param staffId 접수 간호사 사번(이름 대신 표시)
   * @param textPreview 구술 앞부분
   */
  public record BindingNeeded(
      UUID captureId,
      UUID draftId,
      String staffId,
      String textPreview,
      List<PatientCandidateView> candidates,
      Instant createdAt) {}

  /**
   * @param staffId 녹음한 간호사
   */
  public record ReviewWaiting(
      UUID draftId, String emrPatientId, String staffId, Instant createdAt) {}

  /**
   * @param staffId 녹음한 간호사
   */
  public record CopyNeeded(
      UUID draftId, String emrPatientId, String staffId, Instant confirmedAt) {}
}
