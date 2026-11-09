package com.ssafy.nightingale.ward.dto;

import java.util.List;

/**
 * 대시보드가 그리는 배치. 웹 {@code WardLayout}({@code frontend/src/api/types.ts})과 같은 모양이다. 등록 형식({@link
 * LayoutDocument})에서 그리기에 쓰지 않는 값(앵커 좌표 변환·실측 좌표·설정값)을 빼고, 침상·출입문에 설정값의 반경을 붙였다.
 *
 * @param plan 평면도. 없으면 null(웹은 단순 벽으로 그린다)
 */
public record WardLayoutView(
    String configVersion,
    String unit,
    List<Double> bounds,
    List<LayoutDocument.Zone> zones,
    List<LayoutDocument.Segment> walls,
    List<LayoutDocument.Point> anchors,
    List<Bed> beds,
    List<Door> doors,
    List<LayoutDocument.Point> mmwaveSensors,
    LayoutDocument.Plan plan,
    List<LayoutDocument.SignalAnchor> signalAnchors) {

  /** 침상 중심과 반경(settings.bedRadiusM) */
  public record Bed(String id, String zoneId, String label, double x, double y, double radiusM) {}

  /** 출입문 선분과 접근 반경(settings.approachRadiusM) */
  public record Door(
      String id, String zoneId, List<Double> a, List<Double> b, double approachRadiusM) {}

  public static WardLayoutView of(LayoutDocument layout) {
    LayoutSettings settings = layout.settings();
    return new WardLayoutView(
        layout.configVersion(),
        layout.unit(),
        layout.bounds(),
        layout.zones(),
        layout.walls(),
        layout.anchors(),
        layout.beds().stream()
            .map(
                bed ->
                    new Bed(
                        bed.id(),
                        bed.zoneId(),
                        bed.label(),
                        bed.x(),
                        bed.y(),
                        settings.bedRadiusM()))
            .toList(),
        layout.doors().stream()
            .map(
                door ->
                    new Door(
                        door.id(), door.zoneId(), door.a(), door.b(), settings.approachRadiusM()))
            .toList(),
        layout.mmwaveSensors(),
        layout.plan(),
        layout.signalAnchors());
  }
}
