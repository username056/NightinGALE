package com.ssafy.nightingale.safety.dto;

import com.ssafy.nightingale.safety.Alert;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * {@code safety.event.created}·{@code safety.event.updated} 의 payload
 *
 * <ul>
 *   <li>웹 대시보드 {@code SafetyEvent}({@code frontend/src/api/types.ts})와 이름·값 맞춤
 *   <li>값(kind, status)은 소문자. result 는 현장 확인 API(ALM-04) 요청·응답과 같은 대문자 enum 값
 *   <li>수신 폰 수({@code receivedCount})·전달 실패({@code deliveryFailed})는 앱 수신 확인이 없어 안 보냄. 필드가 없으면 웹이
 *       수신 칸 숨김
 * </ul>
 *
 * @param id 경보 ID
 * @param kind 경보 종류. {@code fall}, {@code fall_suspected}, {@code exit_approach}, {@code
 *     pattern_change}(예전에 만든 것만, 새로 만들지 않음)
 * @param status 상태. {@code open}, {@code confirmed}, {@code closed}
 * @param result 현장 확인 결과. 낙상 계열은 {@code FALL}·{@code NOT_FALL}, 위험 구역 접근은 {@code CHECKED}. 현장 확인
 *     전({@code open})이면 null. 종료({@code closed}) 때도 확인 결과를 그대로 실음
 * @param emrPatientId 환자. 환자 미확인 경보면 null
 * @param tagId 경보를 낸 환자 태그 코드(예: patient-tag-01). 앱이 환자 미확인 경보를 방문 태그로 맞출 때 쓴다. 태그 없이 나는 경보(이상행동)는
 *     null
 * @param occurredAt 발생 시각(UTC)
 * @param zoneId 구역(payload 의 {@code zoneId}). 위험 구역 접근 경보는 다가간 위험 구역, 낙상 계열은 넘어진 곳(경보를 만들 때 태그가 있던
 *     구역, 모르면 null)의 도면 구역 ID. 패턴 변화 경보는 구역을 저장하지 않아 null
 * @param roomLabel 발생 당시 병실. EMR roomName 그대로(예: 305호)
 * @param bedNo 발생 당시 침상 번호
 * @param evidence 근거 문구. 위험 구역 접근·패턴 변화 경보는 payload 의 {@code summary}, 낙상 경보는 만드는 곳이 정해지기 전까지 null
 * @param arrivedBy 첫 방문 간호사 EMR staffId
 * @param arrivedAt 첫 방문 시각
 * @param closedAt 종료 시각. 있으면 웹이 열린 경보에서 뺌
 * @param draftId 낙상 후처리 초안
 * @param confirmedOnSite 확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있었는지. false 면 도착 기록 없이 확인, 확인 전이면 null
 */
public record SafetyEventPayload(
    UUID id,
    String kind,
    String status,
    ConfirmResult result,
    String emrPatientId,
    String tagId,
    Instant occurredAt,
    String zoneId,
    String roomLabel,
    Integer bedNo,
    String evidence,
    String arrivedBy,
    Instant arrivedAt,
    Instant closedAt,
    UUID draftId,
    Boolean confirmedOnSite) {

  public static SafetyEventPayload from(Alert alert) {
    return new SafetyEventPayload(
        alert.getId(),
        kindOf(alert.getType()),
        alert.getStatus().name().toLowerCase(Locale.ROOT),
        alert.getResult(),
        alert.getEmrPatientId(),
        alert.getTagId(),
        alert.getOccurredAt(),
        zoneIdOf(alert),
        alert.getRoomName(),
        alert.getBedNo(),
        evidenceOf(alert),
        alert.getArrivedBy(),
        alert.getArrivedAt(),
        alert.getClosedAt(),
        null,
        alert.confirmedOnSite());
  }

  /** 웹 kind 값. 유형 추가 시 여기도 추가해야 컴파일됨 */
  public static String kindOf(AlertType type) {
    return switch (type) {
      case FALL -> "fall";
      case FALL_SUSPECT -> "fall_suspected";
      case BEHAVIOR -> "pattern_change";
      case EXIT_APPROACH -> "exit_approach";
    };
  }

  /**
   * 위험 구역 접근·패턴 변화 경보는 payload 의 summary 를 근거 문구로 쓴다. 위험 구역 접근은 만드는 곳({@code
   * approach.ApproachAlertWriter})의 문구("관계자 외 출입 금지 출입문 2.1 m 접근"), 패턴 변화는 카드({@code
   * pattern.detected})와 같은 문장이다. 낙상 경보는 문구를 만드는 곳이 없어 null
   */
  private static String evidenceOf(Alert alert) {
    if (!SUMMARY_AS_EVIDENCE.contains(alert.getType()) || alert.getPayload() == null) {
      return null;
    }
    return alert.getPayload().get("summary") instanceof String summary ? summary : null;
  }

  /**
   * 만드는 곳이 payload 에 저장한 {@code zoneId} 를 구역으로 쓴다.
   *
   * <ul>
   *   <li>위험 구역 접근({@code approach.ApproachAlertWriter}): 다가간 위험 구역(환자가 있던 구역 {@code
   *       positionZoneId} 가 아님)
   *   <li>낙상 계열({@code fall.detect.FallAlertWriter}): 넘어진 곳. 환자 배정 병실({@code roomLabel})과 다를 수 있다
   *   <li>그 밖의 경보는 구역을 저장하지 않아 null
   * </ul>
   */
  private static String zoneIdOf(Alert alert) {
    if (!ZONE_IN_PAYLOAD.contains(alert.getType()) || alert.getPayload() == null) {
      return null;
    }
    return alert.getPayload().get("zoneId") instanceof String zoneId ? zoneId : null;
  }

  /** payload 의 zoneId 를 구역으로 내보내는 경보 유형 */
  private static final Set<AlertType> ZONE_IN_PAYLOAD =
      EnumSet.of(AlertType.EXIT_APPROACH, AlertType.FALL_SUSPECT, AlertType.FALL);

  /** payload 의 summary 를 근거 문구로 쓰는 경보 유형 */
  private static final Set<AlertType> SUMMARY_AS_EVIDENCE =
      EnumSet.of(AlertType.EXIT_APPROACH, AlertType.BEHAVIOR);
}
