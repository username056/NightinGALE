package com.ssafy.nightingale.route.dto;

import com.ssafy.nightingale.route.RouteFacts;
import com.ssafy.nightingale.route.RouteRepository.JudgedTrip;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 환자의 이동과 경로 판정 목록.
 *
 * @param from 조회 범위 시작(포함)
 * @param to 조회 범위 끝(제외)
 * @param trips 이동, 최근 순
 */
public record RouteListResponse(String emrPatientId, Instant from, Instant to, List<Item> trips) {

  /**
   * 이동 한 번과 그 판정.
   *
   * @param status 판정 상태. 아직 판정 전이면 null
   * @param type different 일 때의 종류
   * @param typeLabel 종류의 한글 이름
   * @param where 어디서부터 달라졌는지
   * @param note 화면에 띄울 한 줄. status 가 different 일 때만 있다. "AI 추정"으로 표시한다
   * @param facts 판정할 때 계산한 사실
   * @param nurseLabel 간호사 평가(correct / wrong / usual). 평가 전이면 null
   */
  public record Item(
      UUID tripId,
      Instant startedAt,
      Instant endedAt,
      @Schema(description = "day / night") String timeSlot,
      String fromZone,
      String toZone,
      List<String> zoneSeq,
      double lengthM,
      int durationS,
      @Schema(
              description = "learning / routine / same / different / skipped / failed",
              nullable = true)
          String status,
      @Schema(
              description =
                  "new_destination / detour / back_and_forth / unusual_time / direction_change",
              nullable = true)
          String type,
      String typeLabel,
      String where,
      String note,
      Integer votes,
      Integer votesDifferent,
      Boolean withImage,
      RouteFacts facts,
      String nurseLabel,
      String nurseNote,
      Instant judgedAt) {

    public static Item of(JudgedTrip row) {
      var t = row.trip();
      var j = row.judgment();
      return new Item(
          t.id(),
          t.startedAt(),
          t.endedAt(),
          t.timeSlot().code(),
          t.fromZone(),
          t.toZone(),
          t.zoneSeq(),
          t.lengthM(),
          t.durationS(),
          j == null ? null : j.status().code(),
          j == null || j.type() == null ? null : j.type().code(),
          j == null || j.type() == null ? null : j.type().label(),
          j == null ? null : j.where(),
          j == null ? null : j.note(),
          j == null ? null : j.votes(),
          j == null ? null : j.votesDifferent(),
          j == null ? null : j.withImage(),
          j == null ? null : j.facts(),
          j == null ? null : j.nurseLabel(),
          j == null ? null : j.nurseNote(),
          j == null ? null : j.judgedAt());
    }
  }
}
