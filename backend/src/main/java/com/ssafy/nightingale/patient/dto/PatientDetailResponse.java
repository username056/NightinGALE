package com.ssafy.nightingale.patient.dto;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.positioning.MonitoringReason;
import com.ssafy.nightingale.positioning.MonitoringStates;
import com.ssafy.nightingale.positioning.MonitoringStatus;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 환자 한 명(API-07): EMR 정보 + 지금 단 태그 + 위치 + 감시 상태. 필드는 노션 API 명세서 API-07 과 같다.
 *
 * @param tagId 지금 연결된 환자 태그. 없으면 null
 * @param position 마지막 위치. 위치 수신(POS-02)이 채우기 전까지 null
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
      EmrPatientLookup lookup, String tagId, MonitoringView monitoring) {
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
        null,
        monitoring,
        lookup.emrStale(),
        lookup.emrFetchedAt());
  }

  /** 환자 카드·상세의 위치(API-06·07 {@code position}). 값은 POS-02 가 채운다 */
  public record PositionView(
      Double x,
      Double y,
      String zoneId,
      String zoneName,
      String state,
      Instant measuredAt,
      String source) {}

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
