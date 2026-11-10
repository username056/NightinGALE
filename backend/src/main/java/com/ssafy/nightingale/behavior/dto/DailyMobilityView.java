package com.ssafy.nightingale.behavior.dto;

import com.ssafy.nightingale.behavior.DailyMobility;
import java.time.LocalDate;

/** 하루 집계 한 건(환자 화면 그래프용). 값 설명은 {@link DailyMobility} */
public record DailyMobilityView(
    LocalDate day,
    Double gaitSpeedMps,
    Double gaitSpeedCv,
    int gaitSegments,
    Double sustainedWalkM,
    Double totalDistanceM,
    Double radiusM,
    Integer zonesVisited,
    int validMin,
    String quality) {

  public static DailyMobilityView from(DailyMobility m) {
    return new DailyMobilityView(
        m.day(),
        m.gaitSpeedMps(),
        m.gaitSpeedCv(),
        m.gaitSegments(),
        m.sustainedWalkM(),
        m.totalDistanceM(),
        m.radiusM(),
        m.zonesVisited(),
        m.validMin(),
        m.quality().code());
  }
}
