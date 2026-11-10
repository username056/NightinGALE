package com.ssafy.nightingale.approach;

import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 병동 배치(공통 도면)에서 위험 구역과 그 출입문을 뽑아 두고, 위치 한 점이 얼마나 가까운지 잰다. 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <ul>
 *   <li>위험 구역: 구역 ID 가 {@code restrictedZoneIds} 에 있거나 종류가 {@code restrictedZoneKinds} 인 구역(관계자 외
 *       출입 금지, 비상계단)
 *   <li>출입문: 배치의 {@code doors}(zoneId 가 위험 구역) + 평면도 {@code plan.openings} 중 가운데 점이 위험 구역 경계선
 *       위({@value #DOOR_ON_EDGE_TOLERANCE_M} m 안)에 있는 것. 공통 도면 v4 는 doors 가 비어 있고 openings 의 {@code
 *       door-staff} 가 관계자 외 출입 금지 아래 벽에 있다
 *   <li>거리: 구역 안이면 0(진입), 문이 있으면 문 선분까지, 문이 없는 구역(비상계단)은 구역 경계까지의 최단 거리
 *   <li>반경: 배치 설정값 {@code settings.approachRadiusM}(기본 3.0 m)
 * </ul>
 */
public final class RestrictedGeometry {

  /** 문 가운데 점이 구역 경계선에서 이만큼 안이면 그 구역의 문으로 본다 */
  static final double DOOR_ON_EDGE_TOLERANCE_M = 0.15;

  /**
   * 가장 가까운 위험 구역.
   *
   * @param zoneId 구역 ID
   * @param zoneLabel 구역 표시 이름(없으면 ID)
   * @param doorId 가장 가까운 문. 문 없는 구역이면 null
   * @param distanceM 문(또는 구역 경계)까지 거리. 구역 안이면 0
   * @param inside 구역 안에 있는지
   */
  public record Hit(
      String zoneId, String zoneLabel, String doorId, double distanceM, boolean inside) {}

  record DoorSegment(String id, double ax, double ay, double bx, double by) {}

  record Target(String zoneId, String label, double[][] polygon, List<DoorSegment> doors) {}

  private final List<Target> targets;
  private final double radiusM;
  private final String configVersion;

  RestrictedGeometry(List<Target> targets, double radiusM, String configVersion) {
    this.targets = List.copyOf(targets);
    this.radiusM = radiusM;
    this.configVersion = configVersion;
  }

  public static RestrictedGeometry of(
      LayoutDocument layout, Set<String> zoneIds, Set<String> zoneKinds) {
    List<Target> targets = new ArrayList<>();
    for (LayoutDocument.Zone zone : layout.zones()) {
      boolean restricted =
          zoneIds.contains(zone.id()) || (zone.kind() != null && zoneKinds.contains(zone.kind()));
      if (!restricted || zone.polygon() == null || zone.polygon().size() < 3) {
        continue;
      }
      double[][] polygon =
          zone.polygon().stream()
              .map(p -> new double[] {p.get(0), p.get(1)})
              .toArray(double[][]::new);
      List<DoorSegment> doors = new ArrayList<>();
      for (LayoutDocument.Door d : layout.doors()) {
        if (zone.id().equals(d.zoneId())) {
          doors.add(
              new DoorSegment(d.id(), d.a().get(0), d.a().get(1), d.b().get(0), d.b().get(1)));
        }
      }
      if (layout.plan() != null) {
        for (LayoutDocument.Opening o : layout.plan().openings()) {
          double mx = (o.a().get(0) + o.b().get(0)) / 2;
          double my = (o.a().get(1) + o.b().get(1)) / 2;
          if (distanceToPolygonEdge(mx, my, polygon) <= DOOR_ON_EDGE_TOLERANCE_M
              && doors.stream().noneMatch(x -> x.id().equals(o.id()))) {
            doors.add(
                new DoorSegment(o.id(), o.a().get(0), o.a().get(1), o.b().get(0), o.b().get(1)));
          }
        }
      }
      targets.add(
          new Target(zone.id(), zone.label() == null ? zone.id() : zone.label(), polygon, doors));
    }
    double radius =
        layout.settings() != null && layout.settings().approachRadiusM() != null
            ? layout.settings().approachRadiusM()
            : LayoutSettings.DEFAULTS.approachRadiusM();
    return new RestrictedGeometry(targets, radius, layout.configVersion());
  }

  /** 접근 반경(m). 배치 설정값 */
  public double radiusM() {
    return radiusM;
  }

  public String configVersion() {
    return configVersion;
  }

  /** 위험 구역이 하나도 없으면 true(감시할 것이 없음) */
  public boolean isEmpty() {
    return targets.isEmpty();
  }

  /** 가장 가까운 위험 구역. 구역 안이면 그 구역(거리 0) */
  public Optional<Hit> nearest(double x, double y) {
    Hit best = null;
    for (Target t : targets) {
      Hit hit;
      if (pointInPolygon(x, y, t.polygon())) {
        hit = new Hit(t.zoneId(), t.label(), nearestDoorId(t, x, y), 0, true);
      } else if (!t.doors().isEmpty()) {
        DoorSegment door = null;
        double d = Double.MAX_VALUE;
        for (DoorSegment s : t.doors()) {
          double dd = distanceToSegment(x, y, s.ax(), s.ay(), s.bx(), s.by());
          if (dd < d) {
            d = dd;
            door = s;
          }
        }
        hit = new Hit(t.zoneId(), t.label(), door.id(), d, false);
      } else {
        hit = new Hit(t.zoneId(), t.label(), null, distanceToPolygonEdge(x, y, t.polygon()), false);
      }
      if (best == null || hit.distanceM() < best.distanceM()) {
        best = hit;
      }
    }
    return Optional.ofNullable(best);
  }

  /** 반경 안(또는 구역 안)인지 */
  public boolean within(Hit hit) {
    return hit.inside() || hit.distanceM() <= radiusM;
  }

  private static String nearestDoorId(Target t, double x, double y) {
    String id = null;
    double d = Double.MAX_VALUE;
    for (DoorSegment s : t.doors()) {
      double dd = distanceToSegment(x, y, s.ax(), s.ay(), s.bx(), s.by());
      if (dd < d) {
        d = dd;
        id = s.id();
      }
    }
    return id;
  }

  /** 점에서 선분까지의 최단 거리 */
  static double distanceToSegment(
      double px, double py, double ax, double ay, double bx, double by) {
    double dx = bx - ax;
    double dy = by - ay;
    double len2 = dx * dx + dy * dy;
    double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
    double cx = ax + t * dx;
    double cy = ay + t * dy;
    return Math.hypot(px - cx, py - cy);
  }

  /** 점에서 다각형 경계까지의 최단 거리 */
  static double distanceToPolygonEdge(double px, double py, double[][] polygon) {
    double best = Double.MAX_VALUE;
    for (int i = 0; i < polygon.length; i++) {
      double[] a = polygon[i];
      double[] b = polygon[(i + 1) % polygon.length];
      best = Math.min(best, distanceToSegment(px, py, a[0], a[1], b[0], b[1]));
    }
    return best;
  }

  /** 짝수-홀수 규칙(ray casting). 경계 위는 안으로 본다 */
  static boolean pointInPolygon(double px, double py, double[][] polygon) {
    boolean inside = false;
    for (int i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
      double xi = polygon[i][0];
      double yi = polygon[i][1];
      double xj = polygon[j][0];
      double yj = polygon[j][1];
      if (distanceToSegment(px, py, xi, yi, xj, yj) < 1e-9) {
        return true;
      }
      boolean intersect = (yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi;
      if (intersect) {
        inside = !inside;
      }
    }
    return inside;
  }
}
