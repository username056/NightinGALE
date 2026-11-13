package com.ssafy.nightingale.route;

import java.util.List;

/**
 * 이동 한 번을 평소 기록과 비교해 코드가 계산한 사실. GMS 에 그대로 주고({@code facts}), 판정과 함께 저장한다. 숫자 계산은 전부 여기서 하고 GMS 에게는
 * 시키지 않는다.
 *
 * @param start 출발 시각 "HH:mm"(병원 시간)
 * @param slot day / night
 * @param lengthM 이동 길이(m)
 * @param durationS 걸린 시간(초)
 * @param fromZone 출발 구역 ID
 * @param toZone 도착 구역 ID
 * @param zoneSeq 지나간 구역 ID 순서
 * @param daysObserved 평소 기록에 이동이 있는 날 수(최대 historyDays)
 * @param historyTrips 평소 기록의 이동 수
 * @param sameOriginTrips 그중 출발 지점이 같은(2칸 이내) 이동 수
 * @param usualDestinations 같은 출발 지점에서 간 도착 구역(많이 간 순, 최대 5개)
 * @param sameOdTrips 출발·도착 지점이 모두 같은(2칸 이내) 평소 이동 수
 * @param sameOdDays 그런 이동이 있던 날 수
 * @param sameOdDaysInSlot 그중 같은 시간대(주간·야간)에 있던 날 수
 * @param usualLengthM 출발·도착이 같은 평소 이동 길이의 중앙값(m). 없으면 null
 * @param newCells 평소 기록의 어떤 이동도 지나지 않은(이웃 칸 포함) 칸 수
 * @param newCellList 그 칸들(최대 20개)
 * @param reversals 되돌아선 횟수(1 m 이상 간 뒤 150도 넘게 방향을 바꿈)
 * @param revisits 지나간 칸을 떠났다가 다시 들어온 횟수
 */
public record RouteFacts(
    String start,
    String slot,
    double lengthM,
    int durationS,
    String fromZone,
    String toZone,
    List<String> zoneSeq,
    int daysObserved,
    int historyTrips,
    int sameOriginTrips,
    List<Destination> usualDestinations,
    int sameOdTrips,
    int sameOdDays,
    int sameOdDaysInSlot,
    Double usualLengthM,
    int newCells,
    List<String> newCellList,
    int reversals,
    int revisits) {

  /** GMS 가 근거로 댈 수 있는 사실 이름. 이 밖의 이름을 근거로 대면 그 근거는 버린다 */
  public static final List<String> EVIDENCE_KEYS =
      List.of(
          "slot",
          "lengthM",
          "toZone",
          "zoneSeq",
          "usualDestinations",
          "sameOdTrips",
          "sameOdDays",
          "sameOdDaysInSlot",
          "usualLengthM",
          "newCells",
          "reversals",
          "revisits",
          "similarPastTrips",
          "nurseNotes",
          "image");

  /**
   * 같은 출발 지점에서 간 도착 구역.
   *
   * @param zone 구역 ID. 모르면 "unknown"
   * @param trips 이동 수
   * @param days 그 이동이 있던 날 수
   */
  public record Destination(String zone, int trips, int days) {}

  /**
   * 평소 경로와 같아 GMS 에 물을 필요가 없는지. 처음 지나는 칸도, 되돌아섬도, 다시 들어온 칸도 없고, 같은 시간대에 같은 출발·도착 이동이 평소 기록에 있을 때만
   * true. 판정 기준이 아니라 GMS 를 부를지 정하는 조건이다.
   */
  public boolean routine() {
    return newCells == 0 && reversals == 0 && revisits == 0 && sameOdDaysInSlot >= 1;
  }
}
