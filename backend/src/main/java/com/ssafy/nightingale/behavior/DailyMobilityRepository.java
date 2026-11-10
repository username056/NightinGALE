package com.ssafy.nightingale.behavior;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** {@code daily_mobility} 읽기·쓰기. 태그·날짜마다 한 행, 같은 날을 다시 집계하면 덮어쓴다. */
@Repository
@RequiredArgsConstructor
public class DailyMobilityRepository {

  private static final String UPSERT =
      """
      INSERT INTO daily_mobility (device_id, emr_patient_id, day, gait_speed_mps, gait_speed_cv,
                                  n_gait_segments, sustained_walk_m, total_distance_m, radius_m,
                                  zones_visited, valid_min, quality)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT (device_id, day) DO UPDATE SET
          emr_patient_id   = EXCLUDED.emr_patient_id,
          gait_speed_mps   = EXCLUDED.gait_speed_mps,
          gait_speed_cv    = EXCLUDED.gait_speed_cv,
          n_gait_segments  = EXCLUDED.n_gait_segments,
          sustained_walk_m = EXCLUDED.sustained_walk_m,
          total_distance_m = EXCLUDED.total_distance_m,
          radius_m         = EXCLUDED.radius_m,
          zones_visited    = EXCLUDED.zones_visited,
          valid_min        = EXCLUDED.valid_min,
          quality          = EXCLUDED.quality,
          updated_at       = now()
      """;

  private static final String SELECT =
      """
      SELECT device_id, emr_patient_id, day, gait_speed_mps, gait_speed_cv, n_gait_segments,
             sustained_walk_m, total_distance_m, radius_m, zones_visited, valid_min, quality
        FROM daily_mobility
      """;

  private static final RowMapper<DailyMobility> ROW =
      (rs, i) ->
          new DailyMobility(
              rs.getObject("device_id", UUID.class),
              rs.getString("emr_patient_id"),
              rs.getObject("day", LocalDate.class),
              number(rs, "gait_speed_mps"),
              number(rs, "gait_speed_cv"),
              rs.getInt("n_gait_segments"),
              number(rs, "sustained_walk_m"),
              number(rs, "total_distance_m"),
              number(rs, "radius_m"),
              rs.getObject("zones_visited", Integer.class),
              rs.getInt("valid_min"),
              MobilityQuality.of(rs.getString("quality")));

  private final JdbcTemplate jdbcTemplate;

  public void upsert(DailyMobility m) {
    jdbcTemplate.update(
        UPSERT,
        m.deviceId(),
        m.emrPatientId(),
        m.day(),
        m.gaitSpeedMps(),
        m.gaitSpeedCv(),
        m.gaitSegments(),
        m.sustainedWalkM(),
        m.totalDistanceM(),
        m.radiusM(),
        m.zonesVisited(),
        m.validMin(),
        m.quality().code());
  }

  public Optional<DailyMobility> find(UUID deviceId, LocalDate day) {
    return jdbcTemplate
        .query(SELECT + " WHERE device_id = ? AND day = ?", ROW, deviceId, day)
        .stream()
        .findFirst();
  }

  /** 환자의 {@code [from, to]} 집계, 날짜 오름차순. 태그를 바꿔 달아도 환자 기준으로 이어진다 */
  public List<DailyMobility> findByPatient(String emrPatientId, LocalDate from, LocalDate to) {
    return jdbcTemplate.query(
        SELECT + " WHERE emr_patient_id = ? AND day BETWEEN ? AND ? ORDER BY day",
        ROW,
        emrPatientId,
        from,
        to);
  }

  /** 그날 집계 행이 있는 태그. 개발용 API 로 넣은 행(위치 이력이 없는 날)도 판정하려고 본다 */
  public List<UUID> deviceIdsOn(LocalDate day) {
    return jdbcTemplate.queryForList(
        "SELECT device_id FROM daily_mobility WHERE day = ?", UUID.class, day);
  }

  static Double number(ResultSet rs, String column) throws SQLException {
    BigDecimal value = rs.getBigDecimal(column);
    return value == null ? null : value.doubleValue();
  }
}
