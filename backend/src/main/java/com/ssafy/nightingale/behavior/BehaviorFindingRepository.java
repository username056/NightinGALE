package com.ssafy.nightingale.behavior;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** {@code behavior_finding} 읽기·쓰기. 규칙 배열·근거 JSON 컬럼이라 JPA 대신 SQL 로 다룬다. */
@Repository
public class BehaviorFindingRepository {

  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  private static final String UPSERT =
      """
      INSERT INTO behavior_finding (emr_patient_id, device_id, day, item, level, baseline_mean, baseline_sd,
                                    baseline_days, current_value, unit, cum7, started_on, days, quality,
                                    rules, evidence)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS text[]), CAST(? AS jsonb))
      ON CONFLICT (emr_patient_id, item, day) DO UPDATE SET
          device_id     = EXCLUDED.device_id,
          level         = EXCLUDED.level,
          baseline_mean = EXCLUDED.baseline_mean,
          baseline_sd   = EXCLUDED.baseline_sd,
          baseline_days = EXCLUDED.baseline_days,
          current_value = EXCLUDED.current_value,
          unit          = EXCLUDED.unit,
          cum7          = EXCLUDED.cum7,
          started_on    = EXCLUDED.started_on,
          days          = EXCLUDED.days,
          quality       = EXCLUDED.quality,
          rules         = EXCLUDED.rules,
          evidence      = EXCLUDED.evidence,
          updated_at    = now()
      RETURNING id
      """;

  private static final String SELECT =
      """
      SELECT id, emr_patient_id, device_id, day, item, level, baseline_mean, baseline_sd, baseline_days,
             current_value, unit, cum7, started_on, days, quality, rules, evidence::text AS evidence
        FROM behavior_finding
      """;

  private final JdbcTemplate jdbcTemplate;
  private final ObjectMapper objectMapper;
  private final RowMapper<BehaviorFinding> row;

  public BehaviorFindingRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
    this.jdbcTemplate = jdbcTemplate;
    this.objectMapper = objectMapper;
    this.row = (rs, i) -> map(rs);
  }

  /**
   * 저장. 같은 환자·항목·날이 있으면 덮어쓴다(경보 ID 는 새 값이 없으면 유지).
   *
   * @return 행 ID
   */
  public UUID upsert(BehaviorFinding f) {
    return jdbcTemplate.queryForObject(
        UPSERT,
        UUID.class,
        f.emrPatientId(),
        f.deviceId(),
        f.day(),
        f.item().code(),
        f.level().code(),
        f.baselineMean(),
        f.baselineSd(),
        f.baselineDays(),
        f.currentValue(),
        f.unit(),
        f.cum7(),
        f.startedOn(),
        f.days(),
        f.quality().code(),
        arrayLiteral(f.rules()),
        f.evidence().isEmpty() ? null : objectMapper.writeValueAsString(f.evidence()));
  }

  /** 그 환자·항목의 {@code day} 이전 마지막 판정. 변화의 시작일·일수를 이어 가는 데 쓴다 */
  public Optional<BehaviorFinding> findLatestBefore(
      String emrPatientId, FindingItem item, LocalDate day) {
    return jdbcTemplate
        .query(
            SELECT + " WHERE emr_patient_id = ? AND item = ? AND day < ? ORDER BY day DESC LIMIT 1",
            row,
            emrPatientId,
            item.code(),
            day)
        .stream()
        .findFirst();
  }

  /** 환자의 {@code [from, to]} 판정, 날짜·항목 순 */
  public List<BehaviorFinding> findByPatient(String emrPatientId, LocalDate from, LocalDate to) {
    return jdbcTemplate.query(
        SELECT + " WHERE emr_patient_id = ? AND day BETWEEN ? AND ? ORDER BY day, item",
        row,
        emrPatientId,
        from,
        to);
  }

  private BehaviorFinding map(ResultSet rs) throws SQLException {
    Array rules = rs.getArray("rules");
    String evidence = rs.getString("evidence");
    return new BehaviorFinding(
        rs.getObject("id", UUID.class),
        rs.getString("emr_patient_id"),
        rs.getObject("device_id", UUID.class),
        rs.getObject("day", LocalDate.class),
        FindingItem.of(rs.getString("item")),
        FindingLevel.of(rs.getString("level")),
        DailyMobilityRepository.number(rs, "baseline_mean"),
        DailyMobilityRepository.number(rs, "baseline_sd"),
        rs.getObject("baseline_days", Integer.class),
        rs.getBigDecimal("current_value").doubleValue(),
        rs.getString("unit"),
        DailyMobilityRepository.number(rs, "cum7"),
        rs.getObject("started_on", LocalDate.class),
        rs.getInt("days"),
        MobilityQuality.of(rs.getString("quality")),
        rules == null ? List.of() : Arrays.asList((String[]) rules.getArray()),
        evidence == null ? Map.of() : objectMapper.readValue(evidence, MAP));
  }

  /** PostgreSQL 배열 리터럴. 규칙 이름에 따옴표·역슬래시가 없다 */
  /** PostgreSQL text[] 리터럴. 세션 저장소도 쓴다 */
  static String arrayLiteral(List<String> values) {
    return values.stream().map(v -> "\"" + v + "\"").collect(Collectors.joining(",", "{", "}"));
  }
}
