package com.ssafy.nightingale.behavior;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 환자 태그의 하루 이동 지표({@code daily_mobility} 한 행, 설계 3.2·4.3).
 *
 * @param deviceId 태그 장치 ID
 * @param emrPatientId 그날 정오에 태그에 연결돼 있던 환자. 없으면 null(판정하지 않음)
 * @param day 집계한 날(병원 시간대)
 * @param gaitSpeedMps 이동 구간에서 잘라 낸 직선 부분 속도의 중앙값(m/s). 직선 부분이 5개 미만이면 null
 * @param gaitSpeedCv 같은 구간 속도의 변동계수. 속도가 null 이면 null
 * @param gaitSegments 속도 계산에 쓴 직선 부분 수
 * @param sustainedWalkM 멈춤 없이 걸은 최대 길이(m). 위치가 없으면 null
 * @param totalDistanceM 이동 구간 길이 합(m). 위치가 없으면 null
 * @param radiusM 회전 반경(m). 위치가 없으면 null
 * @param zonesVisited 머문 구역 종류 수
 * @param validMin 위치가 있는 분 수(기록만 한다. 판정 조건이 아니다)
 * @param quality ok / insufficient
 */
public record DailyMobility(
    UUID deviceId,
    String emrPatientId,
    LocalDate day,
    Double gaitSpeedMps,
    Double gaitSpeedCv,
    int gaitSegments,
    Double sustainedWalkM,
    Double totalDistanceM,
    Double radiusM,
    Integer zonesVisited,
    int validMin,
    MobilityQuality quality) {

  public boolean ok() {
    return quality == MobilityQuality.OK;
  }
}
