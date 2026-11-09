package com.ssafy.nightingale.ward.service;

import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 배치 요청에서 필드 하나로는 볼 수 없는 조건을 검사한다. 빈 값·형식은 Bean Validation 이 먼저 거른다.
 *
 * <ul>
 *   <li>범위는 숫자 4개이고 min &lt; max
 *   <li>구역은 하나 이상, 다각형은 꼭짓점 3개 이상
 *   <li>좌표는 [x, y] 두 숫자
 *   <li>종류마다 ID 가 겹치지 않음
 *   <li>침상·출입문의 zoneId 는 같은 요청의 구역
 *   <li>문 side 는 1 또는 -1
 * </ul>
 */
final class LayoutValidator {

  private LayoutValidator() {}

  /** 맞지 않는 곳 목록. 비었으면 통과 */
  static List<String> problems(LayoutDocument layout) {
    List<String> problems = new ArrayList<>();

    List<Double> bounds = layout.bounds();
    if (bounds.size() != 4) {
      problems.add("bounds 는 [minX, minY, maxX, maxY] 숫자 4개입니다.");
    } else if (bounds.get(0) >= bounds.get(2) || bounds.get(1) >= bounds.get(3)) {
      problems.add("bounds 의 min 이 max 보다 작아야 합니다.");
    }

    if (layout.zones().isEmpty()) {
      problems.add("zones 에 구역이 하나 이상 있어야 합니다.");
    }
    for (LayoutDocument.Zone zone : layout.zones()) {
      polygon("zone " + zone.id(), zone.polygon(), problems);
    }
    for (LayoutDocument.Segment wall : layout.walls()) {
      segment("wall " + wall.id(), wall.a(), wall.b(), problems);
    }
    for (LayoutDocument.Door door : layout.doors()) {
      segment("door " + door.id(), door.a(), door.b(), problems);
    }
    for (Map.Entry<String, List<Double>> anchor : layout.anchorsMeasured().entrySet()) {
      if (anchor.getValue().size() != 2) {
        problems.add("anchorsMeasured " + anchor.getKey() + " 는 [x, y] 입니다.");
      }
    }

    duplicates("zone", layout.zones(), LayoutDocument.Zone::id, problems);
    duplicates("wall", layout.walls(), LayoutDocument.Segment::id, problems);
    duplicates("signalAnchor", layout.signalAnchors(), LayoutDocument.SignalAnchor::id, problems);
    duplicates("anchor", layout.anchors(), LayoutDocument.Point::id, problems);
    duplicates("bed", layout.beds(), LayoutDocument.Bed::id, problems);
    duplicates("door", layout.doors(), LayoutDocument.Door::id, problems);
    duplicates("mmwaveSensor", layout.mmwaveSensors(), LayoutDocument.Point::id, problems);

    LayoutDocument.Plan plan = layout.plan();
    if (plan != null) {
      for (LayoutDocument.ThickSegment wall : plan.walls()) {
        segment("plan wall " + wall.id(), wall.a(), wall.b(), problems);
      }
      for (LayoutDocument.ThickSegment window : plan.windows()) {
        segment("plan window " + window.id(), window.a(), window.b(), problems);
      }
      for (LayoutDocument.Opening opening : plan.openings()) {
        segment("plan opening " + opening.id(), opening.a(), opening.b(), problems);
        if (opening.side() != 1 && opening.side() != -1) {
          problems.add("plan opening " + opening.id() + " 의 side 는 1 또는 -1 입니다.");
        }
      }
      for (LayoutDocument.Solid solid : plan.solids()) {
        polygon("plan solid " + solid.id(), solid.polygon(), problems);
      }
      duplicates("plan wall", plan.walls(), LayoutDocument.ThickSegment::id, problems);
      duplicates("plan window", plan.windows(), LayoutDocument.ThickSegment::id, problems);
      duplicates("plan opening", plan.openings(), LayoutDocument.Opening::id, problems);
      duplicates("plan solid", plan.solids(), LayoutDocument.Solid::id, problems);
    }

    Set<String> zoneIds = new HashSet<>();
    layout.zones().forEach(zone -> zoneIds.add(zone.id()));
    for (LayoutDocument.Bed bed : layout.beds()) {
      if (!zoneIds.contains(bed.zoneId())) {
        problems.add("bed " + bed.id() + " 의 zoneId " + bed.zoneId() + " 가 구역에 없습니다.");
      }
    }
    for (LayoutDocument.Door door : layout.doors()) {
      if (!zoneIds.contains(door.zoneId())) {
        problems.add("door " + door.id() + " 의 zoneId " + door.zoneId() + " 가 구역에 없습니다.");
      }
    }
    return problems;
  }

  /**
   * 기존 값과 합친 뒤의 설정값. 야간 시작과 끝이 같으면 "야간 없음"인지 "하루 종일 야간"인지 알 수 없어 거절한다.
   *
   * @param settings 모든 값이 채워진 설정값
   */
  static List<String> settingsProblems(LayoutSettings settings) {
    if (settings.nightStart().equals(settings.nightEnd())) {
      return List.of(
          "nightStart 와 nightEnd 가 같습니다(" + settings.nightStart() + "). 야간 시간대는 시작과 끝이 달라야 합니다.");
    }
    return List.of();
  }

  private static void polygon(String name, List<List<Double>> points, List<String> problems) {
    if (points.size() < 3) {
      problems.add(name + " 의 polygon 은 꼭짓점 3개 이상입니다.");
    }
    if (points.stream().anyMatch(point -> point.size() != 2)) {
      problems.add(name + " 의 polygon 꼭짓점은 [x, y] 입니다.");
    }
  }

  private static void segment(String name, List<Double> a, List<Double> b, List<String> problems) {
    if (a.size() != 2 || b.size() != 2) {
      problems.add(name + " 의 a·b 는 [x, y] 입니다.");
    }
  }

  private static <T> void duplicates(
      String kind, List<T> items, Function<T, String> id, List<String> problems) {
    Set<String> seen = new HashSet<>();
    for (T item : items) {
      String value = id.apply(item);
      if (!seen.add(value)) {
        problems.add(kind + " ID " + value + " 가 중복입니다.");
      }
    }
  }
}
