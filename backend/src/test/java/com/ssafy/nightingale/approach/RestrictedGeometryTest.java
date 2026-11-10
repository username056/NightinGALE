package com.ssafy.nightingale.approach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 공통 도면 v4 의 관계자 외 출입 금지(폴리곤 [0,10.6]–[11.35,13.6], 문 door-staff [9.05,10.6]–[11.35,10.6])와
 * 비상계단(exit, 문 없음)으로 거리·판정을 확인한다. Docker 불필요.
 */
class RestrictedGeometryTest {

  private static final List<List<Double>> STAFF =
      List.of(List.of(0.0, 10.6), List.of(11.35, 10.6), List.of(11.35, 13.6), List.of(0.0, 13.6));
  private static final List<List<Double>> STAIRS =
      List.of(List.of(-4.9, 0.0), List.of(0.0, 0.0), List.of(0.0, 5.7), List.of(-4.9, 5.7));
  private static final List<List<Double>> ROOM305 =
      List.of(List.of(7.3, 0.0), List.of(14.6, 0.0), List.of(14.6, 8.1), List.of(7.3, 8.1));

  private static LayoutDocument layout(Double radius) {
    return new LayoutDocument(
        "lab-test",
        "m",
        List.of(-4.9, 0.0, 19.5, 13.6),
        List.of(
            new LayoutDocument.Zone("room-101", "room", "305호", "305호", ROOM305),
            new LayoutDocument.Zone("staff-only", "room", "관계자 외 출입 금지", null, STAFF),
            new LayoutDocument.Zone("stairs", "exit", "비상계단", null, STAIRS)),
        List.of(),
        new LayoutDocument.Plan(
            List.of(),
            List.of(
                new LayoutDocument.Opening(
                    "door-305", List.of(13.2, 8.1), List.of(14.1, 8.1), "sliding", -1),
                new LayoutDocument.Opening(
                    "door-staff", List.of(9.05, 10.6), List.of(11.35, 10.6), "double", 1)),
            List.of(),
            List.of()),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        radius == null ? null : new LayoutSettings(1.5, radius, "22:00", "06:00"));
  }

  private final RestrictedGeometry geometry =
      RestrictedGeometry.of(layout(3.0), Set.of("staff-only"), Set.of("exit"));

  @Test
  void picksStaffDoorFromOpeningsAndStairsWithoutDoor() {
    assertThat(geometry.isEmpty()).isFalse();
    assertThat(geometry.radiusM()).isEqualTo(3.0);
    // 복도 가운데(10.2, 9.3): 관계자 외 출입 금지 문 아래 1.3 m
    RestrictedGeometry.Hit hit = geometry.nearest(10.2, 9.3).orElseThrow();
    assertThat(hit.zoneId()).isEqualTo("staff-only");
    assertThat(hit.doorId()).isEqualTo("door-staff");
    assertThat(hit.distanceM()).isCloseTo(1.3, within(1e-6));
    assertThat(hit.inside()).isFalse();
    assertThat(geometry.within(hit)).isTrue();
  }

  @Test
  void room305DoorIsNotRestricted() {
    // 305호 문 바로 앞(13.6, 8.6): 가까운 위험 구역은 관계자 외 출입 금지 문(거리 > 3 m) → 반경 밖
    RestrictedGeometry.Hit hit = geometry.nearest(13.6, 8.6).orElseThrow();
    assertThat(hit.doorId()).isEqualTo("door-staff");
    assertThat(hit.distanceM()).isGreaterThan(3.0);
    assertThat(geometry.within(hit)).isFalse();
  }

  @Test
  void insideRestrictedZoneIsDistanceZero() {
    RestrictedGeometry.Hit hit = geometry.nearest(5.0, 12.0).orElseThrow();
    assertThat(hit.zoneId()).isEqualTo("staff-only");
    assertThat(hit.inside()).isTrue();
    assertThat(hit.distanceM()).isZero();
    assertThat(geometry.within(hit)).isTrue();
  }

  @Test
  void stairsUseZoneEdgeWhenNoDoor() {
    // 휴게실 쪽(-2.0, 7.0): 비상계단 위 경계(y=5.7)까지 1.3 m
    RestrictedGeometry.Hit hit = geometry.nearest(-2.0, 7.0).orElseThrow();
    assertThat(hit.zoneId()).isEqualTo("stairs");
    assertThat(hit.doorId()).isNull();
    assertThat(hit.distanceM()).isCloseTo(1.3, within(1e-6));
  }

  @Test
  void defaultRadiusWhenSettingsMissing() {
    RestrictedGeometry g = RestrictedGeometry.of(layout(null), Set.of("staff-only"), Set.of());
    assertThat(g.radiusM()).isEqualTo(LayoutSettings.DEFAULTS.approachRadiusM());
    assertThat(g.nearest(-2.0, 7.0).orElseThrow().zoneId())
        .isEqualTo("staff-only"); // exit 은 포함 안 함
  }

  @Test
  void summaryText() {
    assertThat(
            ApproachAlertWriter.summaryOf(
                ApproachAlertWriter.Kind.APPROACH,
                new RestrictedGeometry.Hit("staff-only", "관계자 외 출입 금지", "door-staff", 2.14, false)))
        .isEqualTo("관계자 외 출입 금지 출입문 2.1 m 접근");
    assertThat(
            ApproachAlertWriter.summaryOf(
                ApproachAlertWriter.Kind.APPROACH,
                new RestrictedGeometry.Hit("stairs", "비상계단", null, 1.3, false)))
        .isEqualTo("비상계단 1.3 m 접근");
    assertThat(
            ApproachAlertWriter.summaryOf(
                ApproachAlertWriter.Kind.ENTRY,
                new RestrictedGeometry.Hit("stairs", "비상계단", null, 0, true)))
        .isEqualTo("비상계단 진입");
  }
}
