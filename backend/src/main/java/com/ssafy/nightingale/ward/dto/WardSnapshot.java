package com.ssafy.nightingale.ward.dto;

import com.ssafy.nightingale.charting.dto.VisitPayload;
import com.ssafy.nightingale.device.dto.DeviceStatus;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.positioning.MonitoringChanged;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 대시보드 초기 로드·재연결용 병동 현재 상태(API-04). 웹 {@code WardSnapshot}({@code frontend/src/api/types.ts})과 같은
 * 모양이고, 목록 항목은 각 실시간 메시지 payload 와 같다.
 *
 * <p>{@code seq} 는 다른 값을 읽기 전에 읽는다. 그래서 스냅샷에는 seq 까지의 변경이 모두 들어 있고, 그 뒤 변경 일부가 미리 들어 있을 수 있다. 웹은
 * seq 보다 큰 메시지를 그대로 다시 적용한다(같은 값으로 덮어써도 결과가 같다).
 *
 * @param wardId 병동 ID
 * @param seq 이 스냅샷이 반영한 마지막 실시간 메시지 순번. 서버 재시작 뒤에는 0부터
 * @param layout 지금 쓰는 배치. 등록된 배치가 없으면 null
 * @param nurses 병동 간호사(EMR 직원 명단의 NURSE·HEAD_NURSE). EMR 이 응답하지 않으면 빈 목록
 * @param patients 입원 환자(EMR 명단 순). EMR 을 한 번도 읽지 못했으면 빈 목록이고 emrStale=true
 * @param positions 태그별 마지막 위치({@code position.updated} payload). 태그 ID 순
 * @param openEvents 끝나지 않은(open·confirmed) 경보({@code safety.event.*} payload). 최신순
 * @param lastVisits 병동 간호사가 남긴 환자별 마지막 방문({@code visit.changed} payload). 열린 방문은 endedAt 이 null
 * @param devices 병동 장치 연결 상태({@code device.status} payload)
 * @param monitoring 환자별 감시 상태({@code monitoring.changed} payload). 항목이 없으면 감시 중으로 본다
 * @param patterns 환자·항목별 마지막 이상행동 판정({@code pattern.detected} payload). 환자 ID·항목 순. 회복(recovered)은
 *     서버가 오늘 받은 것만. 판정이 없으면 빈 목록
 * @param emrStale 환자 명단이 오래된 것(EMR 다시 읽기 실패)이거나 비어 있는 이유가 EMR 장애면 true
 * @param emrFetchedAt 환자 명단을 EMR 에서 마지막으로 읽은 시각. 읽은 적이 없으면 null
 */
public record WardSnapshot(
    @Schema(example = "ward-3") String wardId,
    @Schema(example = "3병동") String wardName,
    long seq,
    @Schema(nullable = true) WardLayoutView layout,
    List<Nurse> nurses,
    List<Patient> patients,
    List<PositionUpdated> positions,
    List<SafetyEventPayload> openEvents,
    List<VisitPayload> lastVisits,
    List<DeviceStatus> devices,
    List<MonitoringChanged> monitoring,
    List<PatternFinding> patterns,
    boolean emrStale,
    @Schema(nullable = true) Instant emrFetchedAt) {

  /**
   * 병동 간호사.
   *
   * @param id EMR 직원 ID(예: N-001). 초안 확정자·로그인 간호사의 ID 와 같다
   */
  public record Nurse(
      @Schema(example = "N-001") String id, @Schema(example = "간호사 A") String name) {}

  /**
   * 입원 환자. 웹 {@code Patient} 와 같다.
   *
   * @param zoneId 병실 구역. 배치에서 roomName 이 환자 병실과 같은 구역. 없으면 null
   * @param roomLabel EMR 병실 이름(예: 305호)
   * @param bedLabel 침상 표시(예: 2번 침상)
   * @param tagId 지금 단 환자 태그 장치 ID. 없으면 null
   */
  public record Patient(
      @Schema(example = "P-0001") String emrPatientId,
      String name,
      @Schema(example = "room-101", nullable = true) String zoneId,
      @Schema(example = "305호") String roomLabel,
      @Schema(example = "2번 침상") String bedLabel,
      boolean fallHighRisk,
      @Schema(example = "patient-tag-01", nullable = true) String tagId) {}
}
