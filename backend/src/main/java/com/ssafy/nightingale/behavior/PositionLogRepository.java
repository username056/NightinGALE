package com.ssafy.nightingale.behavior;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@code position_log} 읽기·쓰기. 하루 수만 행을 묶어 넣고 범위로 읽는 단순한 표라 JPA 대신 SQL 로 다룬다. */
@Repository
@RequiredArgsConstructor
public class PositionLogRepository {

  private static final String INSERT =
      """
      INSERT INTO position_log (device_id, measured_at, x_m, y_m, zone_id, state, source)
      VALUES (?, ?, ?, ?, ?, ?, ?)
      """;

  private final JdbcTemplate jdbcTemplate;

  /** 여러 행을 한 번에 넣는다. 비어 있으면 아무것도 하지 않는다 */
  public void insertAll(List<PositionLogRow> rows) {
    if (rows.isEmpty()) {
      return;
    }
    jdbcTemplate.batchUpdate(
        INSERT,
        rows,
        rows.size(),
        (ps, row) -> {
          ps.setObject(1, row.deviceId());
          ps.setObject(2, utc(row.measuredAt()));
          ps.setFloat(3, (float) row.x());
          ps.setFloat(4, (float) row.y());
          ps.setString(5, row.zoneId());
          ps.setString(6, row.valid() ? "valid" : "degraded");
          ps.setString(7, row.replay() ? "REPLAY" : "AUTO");
        });
  }

  /**
   * 한 태그의 {@code [from, to)} 위치를 시각 순으로.
   *
   * @param includeReplay 재생 도구가 넣은 위치(REPLAY)도 포함할지
   */
  public List<PositionSample> findBetween(
      UUID deviceId, Instant from, Instant to, boolean includeReplay) {
    return jdbcTemplate.query(
        """
        SELECT measured_at, x_m, y_m, zone_id, state
          FROM position_log
         WHERE device_id = ? AND measured_at >= ? AND measured_at < ?
           AND (source = 'AUTO' OR ?)
         ORDER BY measured_at
        """,
        (rs, i) ->
            new PositionSample(
                rs.getObject("measured_at", OffsetDateTime.class).toInstant(),
                rs.getDouble("x_m"),
                rs.getDouble("y_m"),
                rs.getString("zone_id"),
                "valid".equals(rs.getString("state"))),
        deviceId,
        utc(from),
        utc(to),
        includeReplay);
  }

  /** {@code [from, to)} 에 위치가 하나라도 있는 태그 */
  public List<UUID> deviceIdsBetween(Instant from, Instant to) {
    return jdbcTemplate.queryForList(
        "SELECT DISTINCT device_id FROM position_log WHERE measured_at >= ? AND measured_at < ?",
        UUID.class,
        utc(from),
        utc(to));
  }

  /**
   * 측정 시각이 {@code before} 보다 오래된 행을 지운다.
   *
   * @return 지운 행 수
   */
  public int deleteBefore(Instant before) {
    return jdbcTemplate.update("DELETE FROM position_log WHERE measured_at < ?", utc(before));
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
