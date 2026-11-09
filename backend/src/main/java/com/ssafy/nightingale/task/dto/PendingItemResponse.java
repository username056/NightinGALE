package com.ssafy.nightingale.task.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 미처리 목록 항목. 웹 {@code frontend/src/api/types.ts} 의 {@code PendingItem} 과 같은 모양({@code kind} 로 구분)
 *
 * <ul>
 *   <li>{@code id}: 목록 안에서 항목을 구분하는 키({@code 종류:원본 ID})
 *   <li>시각은 UTC
 * </ul>
 */
@Schema(
    oneOf = {
      PendingItemResponse.UnconfirmedEvent.class,
      PendingItemResponse.BindingNeeded.class,
      PendingItemResponse.DraftReview.class,
      PendingItemResponse.UncopiedRecord.class
    })
public sealed interface PendingItemResponse {

  String kind();

  String id();

  /** 현장 확인 전(OPEN) 경보 */
  record UnconfirmedEvent(
      String kind,
      String id,
      UUID eventId,
      @Schema(description = "fall, fall_suspected") String eventKind,
      @Schema(nullable = true) String emrPatientId,
      @Schema(nullable = true, description = "MVP 는 항상 null") UUID draftId,
      Instant occurredAt)
      implements PendingItemResponse {

    public static UnconfirmedEvent of(
        UUID eventId, String eventKind, String emrPatientId, Instant occurredAt) {
      return new UnconfirmedEvent(
          "unconfirmed_event",
          "event:" + eventId,
          eventId,
          eventKind,
          emrPatientId,
          null,
          occurredAt);
    }
  }

  /**
   * 환자 미정 초안(REVIEW_REQUIRED)
   *
   * <p>draftId 는 넣지 않음: 웹은 환자 선택 뒤 미처리 목록에 처음 보는 draftId 의 {@code draft_review} 가 오면 그 초안을 엶. 여기서
   * draftId 를 주면 이미 아는 초안으로 보고 계속 기다림
   *
   * @param dictationId 접수(capture) ID. 환자 선택은 {@code POST /api/dictations/{dictationId}/resolve}
   * @param text 구술 앞부분
   * @param nurseName 접수 간호사 사번(이름 대신)
   */
  record BindingNeeded(
      String kind,
      String id,
      UUID dictationId,
      String text,
      String nurseName,
      List<BindingCandidate> candidates,
      Instant createdAt)
      implements PendingItemResponse {

    public static BindingNeeded of(
        UUID captureId,
        String text,
        String staffId,
        List<BindingCandidate> candidates,
        Instant createdAt) {
      return new BindingNeeded(
          "binding_needed",
          "binding:" + captureId,
          captureId,
          text,
          staffId,
          candidates,
          createdAt);
    }
  }

  /**
   * 확정 전 검토 대기 초안
   *
   * @param staffId 녹음한 간호사. 앱이 내 녹음만 거를 때 사용
   */
  record DraftReview(
      String kind, String id, UUID draftId, String emrPatientId, String staffId, Instant createdAt)
      implements PendingItemResponse {

    public static DraftReview of(
        UUID draftId, String emrPatientId, String staffId, Instant createdAt) {
      return new DraftReview(
          "draft_review", "draft:" + draftId, draftId, emrPatientId, staffId, createdAt);
    }
  }

  /**
   * 자동 전송 실패가 확실해 수동 복사가 필요한 초안(SEND_FAILED)
   *
   * @param staffId 녹음한 간호사. 앱이 내 녹음만 거를 때 사용
   */
  record UncopiedRecord(
      String kind,
      String id,
      UUID draftId,
      String emrPatientId,
      String staffId,
      Instant confirmedAt)
      implements PendingItemResponse {

    public static UncopiedRecord of(
        UUID draftId, String emrPatientId, String staffId, Instant confirmedAt) {
      return new UncopiedRecord(
          "uncopied_record", "uncopied:" + draftId, draftId, emrPatientId, staffId, confirmedAt);
    }
  }

  /** 환자 후보. EMR 장애·연결 없는 태그면 이름·병실·침상이 null */
  record BindingCandidate(
      String emrPatientId,
      @Schema(nullable = true) String name,
      @Schema(nullable = true) String roomLabel,
      @Schema(nullable = true) String bedLabel) {}
}
