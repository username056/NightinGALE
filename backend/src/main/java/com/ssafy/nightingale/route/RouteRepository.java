package com.ssafy.nightingale.route;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 경로 판정의 DB 읽기·쓰기. {@code position_log}(읽기만), {@code route_trip}, {@code route_judgment}. JSON 컬럼이
 * 많아 JPA 대신 SQL 로 다룬다.
 */
@Repository
public class RouteRepository {

  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};
  private static final TypeReference<List<List<Double>>> PATH = new TypeReference<>() {};

  private static final String TRIP_COLUMNS =
      """
      t.id, t.device_id, t.emr_patient_id, t.started_at, t.ended_at, t.time_slot, t.from_zone, t.to_zone,
      t.zone_seq::text AS zone_seq, t.length_m, t.cells::text AS cells, t.path::text AS path, t.source
      """;

  private static final String JUDGMENT_COLUMNS =
      """
      j.id AS judgment_id, j.status, j.deviation_type, j.where_text, j.note, j.facts::text AS facts,
      j.votes, j.votes_different, j.model, j.with_image, j.nurse_label, j.nurse_note, j.labeled_at,
      j.created_at AS judged_at
      """;

  private final JdbcTemplate jdbcTemplate;
  private final ObjectMapper objectMapper;

  public RouteRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
    this.jdbcTemplate = jdbcTemplate;
    this.objectMapper = objectMapper;
  }

  // ---- position_log (읽기만)

  /** {@code since} 뒤로 위치가 하나라도 있는 태그 */
  public List<UUID> activeDevices(Instant since, boolean includeReplay) {
    return jdbcTemplate.queryForList(
        """
        SELECT DISTINCT device_id FROM position_log
         WHERE measured_at >= ? AND (source = 'AUTO' OR ?)
        """,
        UUID.class,
        utc(since),
        includeReplay);
  }

  /** 가장 큰 위치 행 번호. 행이 없으면 0 */
  public long maxPositionId() {
    Long max =
        jdbcTemplate.queryForObject("SELECT coalesce(max(id), 0) FROM position_log", Long.class);
    return max == null ? 0 : max;
  }

  /**
   * 행 번호가 {@code (afterId, uptoId]} 인 새 위치가 있는 태그와, 그 새 위치 중 가장 이른 측정 시각.
   *
   * <p>측정 시각이 아니라 행 번호로 찾는다. 과거 시각의 위치를 나중에 넣어도(시연 데이터) 새 위치로 잡힌다.
   */
  public Map<UUID, Instant> newPositionsByDevice(long afterId, long uptoId, boolean includeReplay) {
    Map<UUID, Instant> out = new LinkedHashMap<>();
    jdbcTemplate.query(
        """
        SELECT device_id, min(measured_at) AS first_at
          FROM position_log
         WHERE id > ? AND id <= ? AND (source = 'AUTO' OR ?)
         GROUP BY device_id
        """,
        rs -> {
          out.put(
              rs.getObject("device_id", UUID.class),
              rs.getObject("first_at", OffsetDateTime.class).toInstant());
        },
        afterId,
        uptoId,
        includeReplay);
    return out;
  }

  /**
   * 한 태그의 {@code [from, to]} 위치 중 "움직이는 중"인 점만 시각 순으로. 앞이나 뒤의 점과 {@code gap} 이내로 붙어 있는 점만 돌려준다.
   *
   * <p>멈춰 있을 때 10초마다 남는 점은 이동을 자르는 데 필요 없고 양만 많다(하루 수천 행). DB 에서 걸러 읽는다. 이동 사이의 간격은 그대로 남으므로 {@link
   * TripSegmenter#runs} 가 같은 자리에서 끊는다.
   */
  public List<TripPoint> readMoving(
      UUID deviceId, Instant from, Instant to, Duration gap, boolean includeReplay) {
    return jdbcTemplate.query(
        """
        SELECT measured_at, x_m, y_m, zone_id, source
          FROM (SELECT measured_at, x_m, y_m, zone_id, source,
                       measured_at - LAG(measured_at) OVER w AS gap_prev,
                       LEAD(measured_at) OVER w - measured_at AS gap_next
                  FROM position_log
                 WHERE device_id = ? AND measured_at >= ? AND measured_at <= ?
                   AND (source = 'AUTO' OR ?)
                WINDOW w AS (ORDER BY measured_at)) s
         WHERE gap_prev <= make_interval(secs => ?) OR gap_next <= make_interval(secs => ?)
         ORDER BY measured_at
        """,
        (rs, i) ->
            new TripPoint(
                rs.getObject("measured_at", OffsetDateTime.class).toInstant(),
                rs.getDouble("x_m"),
                rs.getDouble("y_m"),
                rs.getString("zone_id"),
                "REPLAY".equals(rs.getString("source"))),
        deviceId,
        utc(from),
        utc(to),
        includeReplay,
        seconds(gap),
        seconds(gap));
  }

  // ---- route_trip

  /**
   * 이동을 저장한다. 같은 태그·출발 시각이 이미 있으면 넣지 않는다.
   *
   * @return 새로 넣었으면 행 ID, 이미 있었으면 빈 값
   */
  public Optional<UUID> insertTrip(Trip trip) {
    return jdbcTemplate
        .query(
            """
            INSERT INTO route_trip (device_id, emr_patient_id, started_at, ended_at, time_slot, from_zone,
                                    to_zone, zone_seq, length_m, cells, path, source)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)
            ON CONFLICT (device_id, started_at) DO NOTHING
            RETURNING id
            """,
            (rs, i) -> rs.getObject("id", UUID.class),
            trip.deviceId(),
            trip.emrPatientId(),
            utc(trip.startedAt()),
            utc(trip.endedAt()),
            trip.timeSlot().code(),
            trip.fromZone(),
            trip.toZone(),
            objectMapper.writeValueAsString(trip.zoneSeq()),
            (float) trip.lengthM(),
            objectMapper.writeValueAsString(trip.cells()),
            objectMapper.writeValueAsString(trip.path()),
            trip.replay() ? "REPLAY" : "AUTO")
        .stream()
        .findFirst();
  }

  /** 그 태그의 마지막 이동이 끝난 시각. 이동이 없으면 빈 값 */
  public Optional<Instant> latestEndedAt(UUID deviceId) {
    OffsetDateTime latest =
        jdbcTemplate.queryForObject(
            "SELECT max(ended_at) FROM route_trip WHERE device_id = ?",
            OffsetDateTime.class,
            deviceId);
    return Optional.ofNullable(latest).map(OffsetDateTime::toInstant);
  }

  /**
   * 평소 기록: 그 태그의 {@code [from, before)} 에 출발한 이동, 시각 순.
   *
   * <p>"평소와 다름"으로 판정된 이동은 뺀다. 한 번 다르게 간 길이 평소에 섞여, 같은 길을 다시 갔을 때 평소처럼 보이지 않게 하기 위해서다(하루 지표 판정이 변화
   * 기간을 기준선에서 빼는 것과 같은 이유). 간호사가 그 판정을 wrong(아님)·usual(원래 그럼)로 평가했으면 평소에 다시 넣는다.
   */
  public List<Trip> findHistory(UUID deviceId, Instant from, Instant before) {
    return jdbcTemplate.query(
        "SELECT "
            + TRIP_COLUMNS
            + """
               FROM route_trip t
               LEFT JOIN route_judgment j ON j.trip_id = t.id
              WHERE t.device_id = ? AND t.started_at >= ? AND t.started_at < ?
                AND NOT (j.status IS NOT DISTINCT FROM 'different'
                         AND j.nurse_label IS DISTINCT FROM 'wrong'
                         AND j.nurse_label IS DISTINCT FROM 'usual')
              ORDER BY t.started_at
            """,
        (rs, i) -> trip(rs),
        deviceId,
        utc(from),
        utc(before));
  }

  public Optional<Trip> findTrip(UUID tripId) {
    return jdbcTemplate
        .query(
            "SELECT " + TRIP_COLUMNS + " FROM route_trip t WHERE t.id = ?",
            (rs, i) -> trip(rs),
            tripId)
        .stream()
        .findFirst();
  }

  /** {@code endedSince} 뒤에 끝났고 아직 판정이 없는 이동, 끝난 순. 최대 {@code limit} 개 */
  public List<Trip> findUnjudged(Instant endedSince, int limit) {
    return jdbcTemplate.query(
        "SELECT "
            + TRIP_COLUMNS
            + """
               FROM route_trip t
               LEFT JOIN route_judgment j ON j.trip_id = t.id
              WHERE j.id IS NULL AND t.ended_at >= ?
              ORDER BY t.ended_at
              LIMIT ?
            """,
        (rs, i) -> trip(rs),
        utc(endedSince),
        limit);
  }

  // ---- route_judgment

  /** 판정을 저장한다. 그 이동의 판정이 이미 있으면 넣지 않는다(두 군데서 동시에 판정한 경우) */
  public void insertJudgment(
      UUID tripId, RouteStatus status, RouteFacts facts, RouteJudge.Verdict v) {
    jdbcTemplate.update(
        """
        INSERT INTO route_judgment (trip_id, status, deviation_type, where_text, note, facts, votes,
                                    votes_different, model, with_image)
        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)
        ON CONFLICT (trip_id) DO NOTHING
        """,
        tripId,
        status.code(),
        v == null || v.type() == null ? null : v.type().code(),
        v == null ? null : v.where(),
        v == null ? null : v.note(),
        objectMapper.writeValueAsString(facts),
        v == null ? 0 : v.votes(),
        v == null ? 0 : v.votesDifferent(),
        v == null ? null : v.model(),
        v != null && v.withImage());
  }

  /** 그 태그에서 {@code since} 뒤에 GMS 로 판정한 이동 수(same·different·failed). 하루 한도 확인용 */
  public int countLlmJudged(UUID deviceId, Instant since) {
    Integer count =
        jdbcTemplate.queryForObject(
            """
            SELECT count(*) FROM route_judgment j JOIN route_trip t ON t.id = j.trip_id
             WHERE t.device_id = ? AND j.created_at >= ? AND j.status IN ('same', 'different', 'failed')
            """,
            Integer.class,
            deviceId,
            utc(since));
    return count == null ? 0 : count;
  }

  /** 환자의 {@code [from, to)} 이동과 판정, 최근 순. 판정이 아직 없는 이동은 judgment 가 null */
  public List<JudgedTrip> findByPatient(
      String emrPatientId, Instant from, Instant to, boolean onlyDifferent, int limit) {
    return jdbcTemplate.query(
        "SELECT "
            + TRIP_COLUMNS
            + ", "
            + JUDGMENT_COLUMNS
            + """
               FROM route_trip t
               LEFT JOIN route_judgment j ON j.trip_id = t.id
              WHERE t.emr_patient_id = ? AND t.started_at >= ? AND t.started_at < ?
                AND (NOT ? OR j.status = 'different')
              ORDER BY t.started_at DESC
              LIMIT ?
            """,
        (rs, i) -> new JudgedTrip(trip(rs), judgment(rs)),
        emrPatientId,
        utc(from),
        utc(to),
        onlyDifferent,
        limit);
  }

  public Optional<JudgedTrip> findJudged(UUID tripId) {
    return jdbcTemplate
        .query(
            "SELECT "
                + TRIP_COLUMNS
                + ", "
                + JUDGMENT_COLUMNS
                + " FROM route_trip t LEFT JOIN route_judgment j ON j.trip_id = t.id WHERE t.id = ?",
            (rs, i) -> new JudgedTrip(trip(rs), judgment(rs)),
            tripId)
        .stream()
        .findFirst();
  }

  /**
   * 간호사 평가를 적는다.
   *
   * @return 판정이 있어서 적었으면 true
   */
  public boolean label(UUID tripId, String label, String note, String staffId, Instant at) {
    return jdbcTemplate.update(
            """
            UPDATE route_judgment
               SET nurse_label = ?, nurse_note = ?, labeled_by = ?, labeled_at = ?
             WHERE trip_id = ?
            """,
            label,
            note,
            staffId,
            utc(at),
            tripId)
        > 0;
  }

  /** 그 환자의 판정 중 간호사 평가가 있는 것, 최근 순. 다음 판정에 참고로 준다 */
  public List<JudgedTrip> recentLabeled(String emrPatientId, int limit) {
    return jdbcTemplate.query(
        "SELECT "
            + TRIP_COLUMNS
            + ", "
            + JUDGMENT_COLUMNS
            + """
               FROM route_judgment j
               JOIN route_trip t ON t.id = j.trip_id
              WHERE t.emr_patient_id = ? AND j.nurse_label IS NOT NULL
              ORDER BY j.labeled_at DESC
              LIMIT ?
            """,
        (rs, i) -> new JudgedTrip(trip(rs), judgment(rs)),
        emrPatientId,
        limit);
  }

  /** 이동과 그 판정. 판정이 아직 없으면 judgment 가 null */
  public record JudgedTrip(Trip trip, Judgment judgment) {}

  /**
   * {@code route_judgment} 한 행.
   *
   * @param type different 일 때만
   * @param facts 판정할 때 계산한 사실
   * @param nurseLabel correct / wrong / usual. 평가 전이면 null
   */
  public record Judgment(
      UUID id,
      RouteStatus status,
      RouteDeviationType type,
      String where,
      String note,
      RouteFacts facts,
      int votes,
      int votesDifferent,
      String model,
      boolean withImage,
      String nurseLabel,
      String nurseNote,
      Instant labeledAt,
      Instant judgedAt) {}

  private Trip trip(ResultSet rs) throws SQLException {
    return new Trip(
        rs.getObject("id", UUID.class),
        rs.getObject("device_id", UUID.class),
        rs.getString("emr_patient_id"),
        instant(rs, "started_at"),
        instant(rs, "ended_at"),
        TimeSlot.of(rs.getString("time_slot")),
        rs.getString("from_zone"),
        rs.getString("to_zone"),
        objectMapper.readValue(rs.getString("zone_seq"), STRINGS),
        Math.round(rs.getDouble("length_m") * 10) / 10.0,
        objectMapper.readValue(rs.getString("cells"), STRINGS),
        objectMapper.readValue(rs.getString("path"), PATH),
        "REPLAY".equals(rs.getString("source")));
  }

  private Judgment judgment(ResultSet rs) throws SQLException {
    UUID id = rs.getObject("judgment_id", UUID.class);
    if (id == null) {
      return null;
    }
    return new Judgment(
        id,
        RouteStatus.of(rs.getString("status")),
        RouteDeviationType.ofCode(rs.getString("deviation_type")).orElse(null),
        rs.getString("where_text"),
        rs.getString("note"),
        objectMapper.readValue(rs.getString("facts"), RouteFacts.class),
        rs.getInt("votes"),
        rs.getInt("votes_different"),
        rs.getString("model"),
        rs.getBoolean("with_image"),
        rs.getString("nurse_label"),
        rs.getString("nurse_note"),
        instant(rs, "labeled_at"),
        instant(rs, "judged_at"));
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private static double seconds(Duration duration) {
    return duration.toMillis() / 1000.0;
  }
}
