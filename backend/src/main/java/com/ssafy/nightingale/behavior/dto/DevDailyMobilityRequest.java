package com.ssafy.nightingale.behavior.dto;

import com.ssafy.nightingale.behavior.DailyMobility;
import com.ssafy.nightingale.behavior.MobilityQuality;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 개발용: 하루 집계를 과거 날짜에 직접 넣는다(설계 5절). 위치 이력 없이 14일 기준선을 바로 만들 때 쓴다.
 *
 * @param tagId 태그 장치 코드(예: patient-tag-01)
 * @param emrPatientId 그날 연결 환자. 비우면 판정하지 않는다
 * @param days 날짜별 값. 같은 날이 이미 있으면 덮어쓴다
 */
public record DevDailyMobilityRequest(
    @NotBlank String tagId, String emrPatientId, @NotEmpty List<@Valid Row> days) {

  /**
   * @param quality ok / insufficient. 비우면 ok
   * @param validMin 비우면 600
   */
  public record Row(
      @NotNull LocalDate day,
      Double gaitSpeedMps,
      Double gaitSpeedCv,
      Integer gaitSegments,
      Double sustainedWalkM,
      Double totalDistanceM,
      Double radiusM,
      Integer zonesVisited,
      Integer validMin,
      String quality) {

    public DailyMobility toDailyMobility(UUID deviceId, String emrPatientId) {
      return new DailyMobility(
          deviceId,
          emrPatientId,
          day,
          gaitSpeedMps,
          gaitSpeedCv,
          gaitSegments == null ? 0 : gaitSegments,
          sustainedWalkM,
          totalDistanceM,
          radiusM,
          zonesVisited,
          validMin == null ? 600 : validMin,
          quality == null || quality.isBlank() ? MobilityQuality.OK : MobilityQuality.of(quality));
    }
  }
}
