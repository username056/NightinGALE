package com.ssafy.nightingale.patient.dto;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.positioning.MonitoringReason;
import com.ssafy.nightingale.positioning.MonitoringStates;
import com.ssafy.nightingale.positioning.MonitoringStatus;
import com.ssafy.nightingale.positioning.PositionUpdated;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;

/**
 * 환자 한 명(API-07): EMR 정보 + 지금 단 태그 + 위치 + 감시 상태. 필드는 노션 API 명세서 API-07 과 같다.
 *
 * @param tagId 지금 연결된 환자 태그. 없으면 null
 * @param position 지금 연결된 태그의 마지막 위치(서버 메모리, {@code position.updated} 와 같은 값). 태그가 없거나 서버가 뜬 뒤 그 태그
 *     위치를 받은 적이 없으면 null. 30초 넘게 끊기면 state {@code unknown} 에 좌표 null
 * @param monitoring 감시 상태(POS-07). 명단을 처음 읽은 뒤 첫 판단(1초 안) 전이면 null
 * @param emrStale EMR 이 응답하지 않아 마지막 명단을 쓰는 중이면 true
 * @param emrFetchedAt 이 환자 정보를 EMR 에서 읽은 시각
 */
public record PatientDetailResponse(
    String emrPatientId,
    String name,
    LocalDate birthDate,
    String sex,
    String roomName,
    int bedNo,
    boolean fallHighRisk,
    String diagnosis,
    LocalDate admittedAt,
    EmrPatientStatus status,
    String tagId,
    PositionView position,
    MonitoringView monitoring,
    boolean emrStale,
    Instant emrFetchedAt) {

  public static PatientDetailResponse of(
      EmrPatientLookup lookup, String tagId, PositionView position, MonitoringView monitoring) {
    EmrPatient p = lookup.patient();
    return new PatientDetailResponse(
        p.emrPatientId(),
        p.name(),
        p.birthDate(),
        p.sex(),
        p.roomName(),
        p.bedNo(),
        p.fallHighRisk(),
        p.diagnosis(),
        p.admittedAt(),
        p.status(),
        tagId,
        position,
        monitoring,
        lookup.emrStale(),
        lookup.emrFetchedAt());
  }

  /**
   * 환자 상세의 위치(API-07 {@code position}). 위치 수신(POS-02)이 메모리에 둔 마지막 위치를 옮긴다.
   *
   * @param x 도면 좌표(m). unknown 이면 null
   * @param y 도면 좌표(m). unknown 이면 null
   * @param zoneId 위치 서버가 정한 구역. 모르면 null
   * @param zoneName 그 구역의 도면 이름(예: 305호). 구역을 모르거나 도면에 없으면 null
   * @param state {@code valid}·{@code degraded}·{@code stale}·{@code unknown}({@code
   *     position.updated} 와 같은 소문자)
   * @param measuredAt 측정 시각
   * @param source {@code AUTO}(실제 위치) 또는 {@code REPLAY}(재생 도구·개발용 입구)
   */
  public record PositionView(
      Double x,
      Double y,
      String zoneId,
      String zoneName,
      String state,
      Instant measuredAt,
      String source) {

    public static PositionView of(PositionUpdated position, String zoneName) {
      return new PositionView(
          position.x(),
          position.y(),
          position.zoneId(),
          zoneName,
          position.state().name().toLowerCase(Locale.ROOT),
          position.measuredAt(),
          (position.replay() ? Source.REPLAY : Source.AUTO).name());
    }
  }

  /**
   * 환자 카드·상세의 감시 상태(API-06·07 {@code monitoring}). 값은 {@code monitoring.changed} 와 같다.
   *
   * @param reason 감시 안 됨의 이유. 감시 중이면 null
   * @param since 이 상태가 시작된 시각
   */
  public record MonitoringView(MonitoringStatus status, MonitoringReason reason, Instant since) {

    public static MonitoringView of(MonitoringStates.Entry entry) {
      return new MonitoringView(entry.status(), entry.reason(), entry.since());
    }
  }
}
