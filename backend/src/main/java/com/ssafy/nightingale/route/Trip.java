package com.ssafy.nightingale.route;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 이동 한 번({@code route_trip} 한 행). 멈춰 있다가 움직이고 다시 멈출 때까지.
 *
 * @param id 행 ID. 저장 전이면 null
 * @param emrPatientId 이동을 시작한 시각에 태그에 연결돼 있던 환자. 없으면 null
 * @param timeSlot 주간·야간
 * @param fromZone 출발 구역 ID. 모르면 null
 * @param toZone 도착 구역 ID. 모르면 null
 * @param zoneSeq 지나간 구역 ID 순서(연속 중복 제거)
 * @param lengthM 이동 길이(m)
 * @param cells 지나간 격자 칸 순서(연속 중복 제거)
 * @param path 위치 점 [x, y] (m, 0.1 단위)
 * @param replay 점 하나라도 재생·시연 위치면 true
 */
public record Trip(
    UUID id,
    UUID deviceId,
    String emrPatientId,
    Instant startedAt,
    Instant endedAt,
    TimeSlot timeSlot,
    String fromZone,
    String toZone,
    List<String> zoneSeq,
    double lengthM,
    List<String> cells,
    List<List<Double>> path,
    boolean replay) {

  public int durationS() {
    return (int) Duration.between(startedAt, endedAt).toSeconds();
  }

  public Trip withId(UUID id) {
    return new Trip(
        id,
        deviceId,
        emrPatientId,
        startedAt,
        endedAt,
        timeSlot,
        fromZone,
        toZone,
        zoneSeq,
        lengthM,
        cells,
        path,
        replay);
  }
}
