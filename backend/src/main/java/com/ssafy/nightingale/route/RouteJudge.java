package com.ssafy.nightingale.route;

import java.util.List;

/** 이동 한 번이 평소 경로와 다른지 판단하는 쪽. 운영은 GMS({@link GmsRouteJudge}), 테스트는 가짜로 바꾼다. */
public interface RouteJudge {

  Verdict judge(Input input);

  /**
   * 판단에 주는 것. 숫자 계산은 {@link RouteFacts} 에서 끝나 있고, 판단하는 쪽은 "이 차이가 의미 있는가"만 본다.
   *
   * @param trip 판정할 이동
   * @param facts 평소와 비교해 계산한 사실
   * @param homeZone 이 환자의 병실 구역(평소 가장 많이 출발한 구역). 모르면 null
   * @param similar 같은 출발 지점의 평소 이동 예
   * @param zones 병동 구역 설명
   * @param nurseNotes 간호사가 이 환자의 예전 판정에 남긴 평가
   * @param mapPng 지도 그림(PNG). 없으면 null
   */
  record Input(
      Trip trip,
      RouteFacts facts,
      String homeZone,
      List<PastTrip> similar,
      List<ZoneInfo> zones,
      List<NurseNote> nurseNotes,
      byte[] mapPng) {}

  /**
   * 평소 이동 예.
   *
   * @param day "MM-dd"
   * @param start "HH:mm"
   */
  record PastTrip(
      String day, String start, String slot, String toZone, double lengthM, List<String> cells) {}

  /**
   * 구역 설명.
   *
   * @param id 구역 ID(위치의 zone_id)
   * @param name 표시 이름(예: 221호)
   * @param kind room / corridor / toilet / exit
   * @param restricted 환자가 들어가면 안 되는 곳(관계자 구역·비상계단)
   * @param xCells 구역이 차지하는 칸 범위 [최소, 최대]
   * @param yCells 구역이 차지하는 칸 범위 [최소, 최대]
   */
  record ZoneInfo(
      String id,
      String name,
      String kind,
      boolean restricted,
      List<Integer> xCells,
      List<Integer> yCells) {}

  /**
   * 간호사 평가.
   *
   * @param label correct / wrong / usual
   * @param note 간호사가 적은 말. 없으면 null
   * @param trip 평가한 이동 요약(예: "14:05 day room-101 → lounge, different/new_destination")
   */
  record NurseNote(String label, String note, String trip) {}

  /**
   * 판단 결과.
   *
   * @param failed 쓸 수 있는 응답이 하나도 없었으면 true
   * @param different 과반이 "다르다"고 했으면 true
   * @param type 다를 때의 종류. 아니면 null
   * @param where 어디서부터 달라졌는지
   * @param note 화면에 띄울 한 줄. 진단명이 섞였으면 null(부르는 쪽이 기본 문구를 쓴다)
   * @param evidence 근거로 댄 사실 이름
   * @param votes 형식이 맞는 응답 수
   * @param votesDifferent 그중 "다르다" 수
   * @param withImage 지도 그림을 같이 보냈는지
   * @param model 쓴 모델 이름
   */
  record Verdict(
      boolean failed,
      boolean different,
      RouteDeviationType type,
      String where,
      String note,
      List<String> evidence,
      int votes,
      int votesDifferent,
      boolean withImage,
      String model) {

    public static Verdict failure(boolean withImage, String model) {
      return new Verdict(true, false, null, null, null, List.of(), 0, 0, withImage, model);
    }
  }
}
