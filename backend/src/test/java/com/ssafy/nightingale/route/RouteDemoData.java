package com.ssafy.nightingale.route;

import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * 경로 판정 시연 데이터. 가상 환자 한 명이 221호(room-101) 침대에서 14일 동안 평소대로 다닌 이동과, 오늘의 평소와 다른 이동 세 가지.
 *
 * <p>같은 데이터를 세 곳에서 쓴다: 단위 테스트(메모리에서 판정 흐름 확인), 통합 테스트(DB 에 넣고 스캐너 확인), 서버에 넣는 SQL({@code
 * backend/tools/route_demo/seed_route_demo.sql}, {@link #seedSql}). 좌표는 3병동 공통 도면(V13·V17)에 맞췄다.
 *
 * <p>시각은 절대 시각이 아니라 "기준"으로 적어 둔다. 언제 넣어도 평소 14일과 방금 일어난 이동이 되게 하기 위해서다.
 *
 * <ul>
 *   <li>H: 오늘 0시(병원 시간)에서 dayOffset 일 전 + 하루 중 초
 *   <li>R: 지금에서 baseSec 초 전
 *   <li>N: 가장 최근의 새벽 03:12(30분 넘게 지난 것) + 초
 * </ul>
 *
 * 실제 환자 데이터가 아니다. 난수 씨앗이 고정이라 결과는 매번 같다.
 */
final class RouteDemoData {

  static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  static final int HISTORY_DAYS = 14;

  /** 야간 시연 이동의 기준 시각 03:12 (하루 중 초) */
  static final int NIGHT_BASE_SEC = 3 * 3600 + 12 * 60;

  /** 야간 시연 이동은 지금보다 이만큼은 전이어야 한다 */
  static final Duration NIGHT_MIN_AGE = Duration.ofMinutes(30);

  // 평소 다니는 지점 (지도 좌표 m)
  static final double[] BED = {9.5, 3.0};
  static final double[] ROOM_IN = {13.0, 6.5};
  static final double[] DOOR_IN = {13.65, 7.6};
  static final double[] DOOR_OUT = {13.65, 9.35};
  static final double[] TOILET_TURN = {18.8, 9.35};
  static final double[] TOILET_DOOR = {18.8, 7.6};
  static final double[] TOILET = {17.5, 5.0};
  static final double[] LOUNGE_EDGE = {0.5, 9.35};
  static final double[] LOUNGE = {-2.5, 9.5};
  static final double[] WINDOW = {12.5, 1.2};

  static final double[][] TO_TOILET = {
    BED, ROOM_IN, DOOR_IN, DOOR_OUT, TOILET_TURN, TOILET_DOOR, TOILET
  };
  static final double[][] TO_LOUNGE = {BED, ROOM_IN, DOOR_IN, DOOR_OUT, LOUNGE_EDGE, LOUNGE};
  static final double[][] TO_WINDOW = {BED, WINDOW};

  /** 평소와 다른 이동 1: 밤에 복도 서쪽 끝을 지나 비상계단(stairs) 안으로 */
  static final double[][] TO_STAIRS = {
    BED, ROOM_IN, DOOR_IN, DOOR_OUT, LOUNGE_EDGE, {-0.65, 8.0}, {-0.65, 5.2}, {-2.0, 4.0}
  };

  /** 평소와 다른 이동 2: 화장실로 가다가 복도에서 되돌아오기를 반복 */
  static final double[][] TO_TOILET_BACK_AND_FORTH = {
    BED,
    ROOM_IN,
    DOOR_IN,
    DOOR_OUT,
    {17.0, 9.35},
    {14.5, 9.35},
    {17.5, 9.35},
    {15.0, 9.35},
    TOILET_TURN,
    TOILET_DOOR,
    TOILET
  };

  /** 평소와 다른 이동 3: 옆 병실 222호(room-303) 안으로 */
  static final double[][] TO_OTHER_ROOM = {
    BED, ROOM_IN, DOOR_IN, DOOR_OUT, {6.35, 9.35}, {6.35, 7.6}, {4.0, 4.5}
  };

  static final String ROUTINE_TOILET = "today-routine-toilet";
  static final String ROUTINE_TOILET_BACK = "today-routine-toilet-back";
  static final String OTHER_ROOM = "today-other-room";
  static final String OTHER_ROOM_BACK = "today-other-room-back";
  static final String BACK_AND_FORTH = "today-back-and-forth";
  static final String BACK_AND_FORTH_BACK = "today-back-and-forth-back";
  static final String NIGHT_STAIRS = "night-stairs";
  static final String NIGHT_STAIRS_BACK = "night-stairs-back";

  enum Anchor {
    HISTORY('H'),
    RECENT('R'),
    NIGHT('N');

    final char code;

    Anchor(char code) {
      this.code = code;
    }
  }

  /** 점 하나. 시각은 기준(anchor)과 초로 적는다 */
  record DemoPoint(
      Anchor anchor, int dayOffset, int baseSec, int offSec, double x, double y, String zone) {

    Instant at(Instant now) {
      LocalDate today = now.atZone(ZONE).toLocalDate();
      return switch (anchor) {
        case HISTORY ->
            today.minusDays(dayOffset).atStartOfDay(ZONE).toInstant().plusSeconds(baseSec + offSec);
        case RECENT ->
            now.truncatedTo(ChronoUnit.SECONDS).minusSeconds(baseSec).plusSeconds(offSec);
        case NIGHT -> nightDay(now).atStartOfDay(ZONE).toInstant().plusSeconds(baseSec + offSec);
      };
    }
  }

  /** 이동 한 번 */
  record DemoTrip(String label, List<DemoPoint> points) {}

  private RouteDemoData() {}

  /** 가장 최근의 03:12 가 30분 넘게 지났으면 오늘, 아니면 어제 */
  static LocalDate nightDay(Instant now) {
    LocalDate today = now.atZone(ZONE).toLocalDate();
    Instant todayNight = today.atStartOfDay(ZONE).toInstant().plusSeconds(NIGHT_BASE_SEC);
    return todayNight.isAfter(now.minus(NIGHT_MIN_AGE)) ? today.minusDays(1) : today;
  }

  /** 평소 14일의 이동과 오늘의 이동 전부(시각 기준 형태) */
  static List<DemoTrip> trips() {
    Random random = new Random(20261113L);
    List<DemoTrip> trips = new ArrayList<>();
    for (int day = HISTORY_DAYS; day >= 1; day--) {
      if (day != 4 && day != 9) { // 14일 중 12일은 밤에 화장실에 다녀온다
        roundTrip(trips, random, day, 2 * 3600 + 30 * 60, TO_TOILET, 360, "night-toilet");
      }
      roundTrip(trips, random, day, 7 * 3600 + 10 * 60, TO_TOILET, 300, "morning-toilet");
      roundTrip(trips, random, day, 10 * 3600, TO_WINDOW, 480, "window");
      roundTrip(trips, random, day, 14 * 3600, TO_LOUNGE, 2400, "lounge");
      roundTrip(trips, random, day, 17 * 3600 + 30 * 60, TO_TOILET, 300, "evening-toilet");
      roundTrip(trips, random, day, 21 * 3600 + 30 * 60, TO_TOILET, 300, "bedtime-toilet");
    }
    // 오늘: 평소대로 화장실 → 옆 병실 → 복도에서 왔다 갔다 → (밤) 비상계단
    trips.add(walk(ROUTINE_TOILET, Anchor.RECENT, 0, 55 * 60, 0, random, 0.8, TO_TOILET));
    trips.add(
        walk(ROUTINE_TOILET_BACK, Anchor.RECENT, 0, 50 * 60, 0, random, 0.8, reversed(TO_TOILET)));
    trips.add(walk(OTHER_ROOM, Anchor.RECENT, 0, 42 * 60, 0, random, 0.8, TO_OTHER_ROOM));
    trips.add(
        walk(OTHER_ROOM_BACK, Anchor.RECENT, 0, 38 * 60, 0, random, 0.8, reversed(TO_OTHER_ROOM)));
    trips.add(
        walk(BACK_AND_FORTH, Anchor.RECENT, 0, 28 * 60, 0, random, 0.75, TO_TOILET_BACK_AND_FORTH));
    trips.add(
        walk(BACK_AND_FORTH_BACK, Anchor.RECENT, 0, 22 * 60, 0, random, 0.8, reversed(TO_TOILET)));
    trips.add(walk(NIGHT_STAIRS, Anchor.NIGHT, 0, NIGHT_BASE_SEC, 0, random, 0.7, TO_STAIRS));
    trips.add(
        walk(
            NIGHT_STAIRS_BACK,
            Anchor.NIGHT,
            0,
            NIGHT_BASE_SEC,
            480,
            random,
            0.7,
            reversed(TO_STAIRS)));
    return trips;
  }

  /** 지금 시각을 넣어 실제 시각의 점들로 바꾼다. 이름 → 점(시각 순) */
  static Map<String, List<TripPoint>> materialize(Instant now) {
    Map<String, List<TripPoint>> out = new LinkedHashMap<>();
    for (DemoTrip trip : trips()) {
      out.put(
          trip.label(),
          trip.points().stream()
              .map(p -> new TripPoint(p.at(now), p.x(), p.y(), p.zone(), true))
              .toList());
    }
    return out;
  }

  /** 모든 점을 시각 순으로. position_log 에 넣는 순서와 같다 */
  static List<TripPoint> allPoints(Instant now) {
    return materialize(now).values().stream()
        .flatMap(List::stream)
        .sorted(java.util.Comparator.comparing(TripPoint::at))
        .toList();
  }

  private static void roundTrip(
      List<DemoTrip> trips,
      Random random,
      int day,
      int secOfDay,
      double[][] route,
      int stayS,
      String name) {
    int start = secOfDay + random.nextInt(-480, 481); // 출발 시각은 ±8분 흔든다
    double speed = 0.7 + random.nextDouble() * 0.2;
    DemoTrip out =
        walk("d" + day + "-" + name, Anchor.HISTORY, day, start, 0, random, speed, route);
    trips.add(out);
    int backStart = start + out.points().size() + stayS;
    trips.add(
        walk(
            "d" + day + "-" + name + "-back",
            Anchor.HISTORY,
            day,
            backStart,
            0,
            random,
            speed,
            reversed(route)));
  }

  /** 꺾은선을 따라 1초에 한 점씩. 좌표에는 UWB 흔들림을 흉내 낸 작은 잡음(σ 0.08 m)을 더한다 */
  private static DemoTrip walk(
      String label,
      Anchor anchor,
      int dayOffset,
      int baseSec,
      int startOffSec,
      Random random,
      double speed,
      double[][] route) {
    List<DemoPoint> points = new ArrayList<>();
    int second = startOffSec;
    points.add(point(anchor, dayOffset, baseSec, second++, route[0][0], route[0][1], random));
    double carry = 0;
    for (int i = 1; i < route.length; i++) {
      double ax = route[i - 1][0];
      double ay = route[i - 1][1];
      double bx = route[i][0];
      double by = route[i][1];
      double length = Math.hypot(bx - ax, by - ay);
      double pos = speed - carry;
      while (pos <= length) {
        double t = pos / length;
        points.add(
            point(
                anchor,
                dayOffset,
                baseSec,
                second++,
                ax + (bx - ax) * t,
                ay + (by - ay) * t,
                random));
        pos += speed;
      }
      carry = length - (pos - speed);
    }
    double[] end = route[route.length - 1];
    points.add(point(anchor, dayOffset, baseSec, second, end[0], end[1], random));
    return new DemoTrip(label, points);
  }

  private static DemoPoint point(
      Anchor anchor, int dayOffset, int baseSec, int offSec, double x, double y, Random random) {
    double nx = Math.round((x + random.nextGaussian() * 0.08) * 100) / 100.0;
    double ny = Math.round((y + random.nextGaussian() * 0.08) * 100) / 100.0;
    return new DemoPoint(anchor, dayOffset, baseSec, offSec, nx, ny, zoneOf(nx, ny));
  }

  private static double[][] reversed(double[][] route) {
    double[][] out = new double[route.length][];
    for (int i = 0; i < route.length; i++) {
      out[i] = route[route.length - 1 - i];
    }
    return out;
  }

  // ---- 3병동 공통 도면 (V13 의 구역·벽, V17 의 병실 이름)

  private record ZoneDef(String id, String kind, String name, double[][] polygon) {}

  private static final List<ZoneDef> ZONES =
      List.of(
          new ZoneDef(
              "room-303", "room", "222호", new double[][] {{0, 0}, {7.3, 0}, {7.3, 8.1}, {0, 8.1}}),
          new ZoneDef(
              "room-101",
              "room",
              "221호",
              new double[][] {{7.3, 0}, {14.6, 0}, {14.6, 8.1}, {7.3, 8.1}}),
          new ZoneDef(
              "corridor",
              "corridor",
              "복도",
              new double[][] {{0, 8.1}, {19.5, 8.1}, {19.5, 10.6}, {0, 10.6}}),
          new ZoneDef(
              "staff-only",
              "room",
              "관계자 외 출입 금지",
              new double[][] {{0, 10.6}, {11.35, 10.6}, {11.35, 13.6}, {0, 13.6}}),
          new ZoneDef(
              "lounge",
              "corridor",
              "휴게실",
              new double[][] {{-4.9, 5.7}, {0, 5.7}, {0, 13.6}, {-4.9, 13.6}}),
          new ZoneDef(
              "stairs", "exit", "비상계단", new double[][] {{-4.9, 0}, {0, 0}, {0, 5.7}, {-4.9, 5.7}}),
          new ZoneDef(
              "toilet",
              "toilet",
              "화장실",
              new double[][] {{14.6, 0}, {19.5, 0}, {19.5, 8.1}, {14.6, 8.1}}));

  private static final double[][][] WALLS = {
    {{-4.9, 0}, {19.5, 0}},
    {{19.5, 0}, {19.5, 13.6}},
    {{19.5, 13.6}, {-4.9, 13.6}},
    {{-4.9, 13.6}, {-4.9, 0}},
    {{0, 0}, {0, 8.1}},
    {{0, 10.6}, {0, 13.6}},
    {{14.6, 0}, {14.6, 8.1}},
    {{7.3, 0}, {7.3, 8.1}},
    {{0, 8.1}, {5.9, 8.1}},
    {{6.8, 8.1}, {7.3, 8.1}},
    {{7.3, 8.1}, {13.2, 8.1}},
    {{14.1, 8.1}, {14.6, 8.1}},
    {{0, 10.6}, {9.05, 10.6}},
    {{11.35, 10.6}, {11.35, 13.6}},
    {{11.35, 10.6}, {19.5, 10.6}},
    {{-4.9, 5.7}, {-1.3, 5.7}},
    {{14.6, 8.1}, {18.1, 8.1}}
  };

  /** 위치 서버처럼 앞에서부터 처음 맞는 구역 */
  static String zoneOf(double x, double y) {
    for (ZoneDef zone : ZONES) {
      if (contains(zone.polygon(), x, y)) {
        return zone.id();
      }
    }
    return null;
  }

  private static boolean contains(double[][] polygon, double x, double y) {
    boolean inside = false;
    for (int i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
      double xi = polygon[i][0];
      double yi = polygon[i][1];
      double xj = polygon[j][0];
      double yj = polygon[j][1];
      if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) {
        inside = !inside;
      }
    }
    return inside;
  }

  /** 3병동 공통 도면과 같은 배치(구역·벽·범위·기본 설정값) */
  static LayoutDocument layout() {
    List<LayoutDocument.Zone> zones =
        ZONES.stream()
            .map(
                z ->
                    new LayoutDocument.Zone(
                        z.id(),
                        z.kind(),
                        z.name(),
                        "room".equals(z.kind()) && !z.id().equals("staff-only") ? z.name() : null,
                        polygon(z.polygon())))
            .toList();
    List<LayoutDocument.ThickSegment> walls = new ArrayList<>();
    for (int i = 0; i < WALLS.length; i++) {
      walls.add(
          new LayoutDocument.ThickSegment(
              "w" + i,
              List.of(WALLS[i][0][0], WALLS[i][0][1]),
              List.of(WALLS[i][1][0], WALLS[i][1][1]),
              0.15));
    }
    return new LayoutDocument(
        "demo-layout",
        "m",
        List.of(-4.9, 0.0, 19.5, 13.6),
        zones,
        List.of(),
        new LayoutDocument.Plan(walls, List.of(), List.of(), List.of()),
        null,
        Map.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        LayoutSettings.DEFAULTS);
  }

  private static List<List<Double>> polygon(double[][] points) {
    List<List<Double>> out = new ArrayList<>();
    for (double[] p : points) {
      out.add(List.of(p[0], p[1]));
    }
    return out;
  }

  // ---- 서버에 넣는 SQL

  /**
   * 시연 데이터를 넣는 psql 스크립트. 태그(없으면 만든다)와 환자를 변수로 받는다.
   *
   * <p>다시 돌려도 된다: 그 태그의 시연 위치(REPLAY)와 이동·판정을 지우고 새로 넣는다. 시각은 넣는 순간을 기준으로 계산된다.
   */
  static String seedSql() {
    StringBuilder sql = new StringBuilder();
    sql.append(
        """
        -- 경로 판정 시연 데이터. 가상 환자 한 명의 평소 14일 이동과 오늘의 평소와 다른 이동(옆 병실, 복도에서 왔다 갔다, 밤에 비상계단).
        -- 이 파일은 테스트 코드가 만든다(backend/src/test/.../route/RouteDemoData.java, RouteDemoSeedWriterTest). 손으로 고치지 않는다.
        -- 실제 환자 데이터가 아니다.
        --
        -- 넣기:  psql -v tag=route-demo-tag -v patient=<EMR 환자 ID> -f seed_route_demo.sql
        --   tag      시연용 태그 코드. 없으면 3병동 환자 태그로 만든다. 실제 태그를 쓰면 그 태그의 진짜 위치와 섞이므로 전용 코드를 쓴다
        --   patient  이 태그에 연결할 환자. 태그에 열린 연결이 없을 때만 20일 전부터 연결한 것으로 넣는다
        -- 다시 넣기: 같은 명령을 다시 실행한다. 그 태그의 시연 위치(source = REPLAY)와 이동·판정을 지우고 새로 넣는다.
        -- 지우기: 파일 끝의 주석 참고.
        --
        -- 넣은 뒤 서버가 10초 안에 이동을 만들고, 최근 24시간 안의 이동을 한 바퀴에 3개씩 판정한다.
        -- 확인:  GET /api/patients/<EMR 환자 ID>/routes  (status = different 인 것이 "평소 경로와 다름")
        \\set ON_ERROR_STOP on
        BEGIN;

        INSERT INTO device (code, kind, board, ward_id)
        SELECT :'tag', 'patient_tag', 'demo', w.id FROM ward w WHERE w.code = 'ward-3'
        ON CONFLICT (code) DO NOTHING;

        INSERT INTO patient_link (emr_patient_id, device_id, linked_at)
        SELECT :'patient', d.id, now() - interval '20 days'
          FROM device d
         WHERE d.code = :'tag'
           AND NOT EXISTS (SELECT 1 FROM patient_link l WHERE l.device_id = d.id AND l.unlinked_at IS NULL);

        DELETE FROM route_trip WHERE device_id = (SELECT id FROM device WHERE code = :'tag');
        DELETE FROM position_log
         WHERE device_id = (SELECT id FROM device WHERE code = :'tag') AND source = 'REPLAY';

        -- a: H 평소(오늘 0시에서 day_off 일 전 + 초), R 방금(지금에서 base_sec 초 전 + 초), N 가장 최근 새벽 03:12 + 초
        CREATE TEMP TABLE route_demo_point (
            a char(1), day_off int, base_sec int, off_sec int, x real, y real, zone text
        ) ON COMMIT DROP;

        """);
    List<DemoPoint> points = trips().stream().flatMap(t -> t.points().stream()).toList();
    for (int i = 0; i < points.size(); i += 400) {
      sql.append("INSERT INTO route_demo_point VALUES\n");
      List<DemoPoint> chunk = points.subList(i, Math.min(i + 400, points.size()));
      for (int k = 0; k < chunk.size(); k++) {
        DemoPoint p = chunk.get(k);
        sql.append(
            String.format(
                Locale.ROOT,
                "('%c',%d,%d,%d,%.2f,%.2f,%s)%s\n",
                p.anchor().code,
                p.dayOffset(),
                p.baseSec(),
                p.offSec(),
                p.x(),
                p.y(),
                p.zone() == null ? "NULL" : "'" + p.zone() + "'",
                k == chunk.size() - 1 ? ";" : ","));
      }
    }
    sql.append(
        """

        INSERT INTO position_log (device_id, measured_at, x_m, y_m, zone_id, state, source)
        SELECT d.id,
               CASE p.a
                 WHEN 'H' THEN (t.d0 - p.day_off * interval '1 day'
                                + (p.base_sec + p.off_sec) * interval '1 second') AT TIME ZONE 'Asia/Seoul'
                 WHEN 'R' THEN t.n0 - p.base_sec * interval '1 second' + p.off_sec * interval '1 second'
                 ELSE (t.night0 + (p.base_sec + p.off_sec) * interval '1 second') AT TIME ZONE 'Asia/Seoul'
               END,
               p.x, p.y, p.zone, 'valid', 'REPLAY'
          FROM route_demo_point p
         CROSS JOIN device d
         CROSS JOIN (
               SELECT s.d0, s.n0,
                      CASE WHEN (s.d0 + %d * interval '1 second') AT TIME ZONE 'Asia/Seoul'
                                > now() - interval '%d minutes'
                           THEN s.d0 - interval '1 day' ELSE s.d0 END AS night0
                 FROM (SELECT date_trunc('day', now() AT TIME ZONE 'Asia/Seoul') AS d0,
                              date_trunc('second', now()) AS n0) s) t
         WHERE d.code = :'tag';

        COMMIT;

        -- 지우기(시연이 끝난 뒤):
        --   BEGIN;
        --   DELETE FROM route_trip WHERE device_id = (SELECT id FROM device WHERE code = 'route-demo-tag');
        --   DELETE FROM position_log WHERE device_id = (SELECT id FROM device WHERE code = 'route-demo-tag');
        --   DELETE FROM patient_link WHERE device_id = (SELECT id FROM device WHERE code = 'route-demo-tag');
        --   DELETE FROM device WHERE code = 'route-demo-tag';
        --   COMMIT;
        """
            .formatted(NIGHT_BASE_SEC, NIGHT_MIN_AGE.toMinutes()));
    return sql.toString();
  }
}
