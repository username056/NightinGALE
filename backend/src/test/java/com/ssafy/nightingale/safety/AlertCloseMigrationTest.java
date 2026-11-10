package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V14 데이터 보정. 같은 DB 의 별도 스키마에 V13 까지 올리고 옛 데이터를 넣은 뒤 V14 를 적용한다.
 *
 * <ul>
 *   <li>CONFIRMED + NOT_FALL → CLOSED, closed_at = confirmed_at, version +1
 *   <li>closed_at 없는 CLOSED 는 closed_at 만 채움
 *   <li>FALL 확인·OPEN 경보는 그대로
 *   <li>이후 closed_at 없는 CLOSED 는 제약 위반
 * </ul>
 */
class AlertCloseMigrationTest extends AbstractIntegrationTest {

  private static final String SCHEMA = "v14_migration_check";
  private static final Instant CONFIRMED_AT = Instant.parse("2026-11-01T00:00:00Z");

  @Autowired private DataSource dataSource;
  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void dropSchema() {
    jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  void closesLegacyNotFallAlertsAndBackfillsClosedAtBeforeAddingTheConstraint() {
    flywayUpTo("13").migrate();
    UUID notFall = insert("CONFIRMED", "NOT_FALL");
    UUID fall = insert("CONFIRMED", "FALL");
    UUID closedWithoutTime = insert("CLOSED", "FALL");
    UUID open = insert("OPEN", null);

    flywayUpTo("14").migrate();

    assertThat(row(notFall)).containsEntry("status", "CLOSED").containsEntry("version", 1);
    assertThat(closedAt(notFall)).isEqualTo(CONFIRMED_AT);
    assertThat(row(fall)).containsEntry("status", "CONFIRMED").containsEntry("version", 0);
    assertThat(closedAt(fall)).isNull();
    assertThat(row(closedWithoutTime))
        .containsEntry("status", "CLOSED")
        .containsEntry("version", 1);
    assertThat(closedAt(closedWithoutTime)).isEqualTo(CONFIRMED_AT);
    assertThat(row(open)).containsEntry("status", "OPEN").containsEntry("version", 0);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE " + SCHEMA + ".alert SET status = 'CLOSED' WHERE id = ?", open))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private Flyway flywayUpTo(String target) {
    return Flyway.configure()
        .dataSource(dataSource)
        .locations("classpath:db/migration")
        .schemas(SCHEMA)
        .target(target)
        .load();
  }

  private UUID insert(String status, String result) {
    boolean confirmed = result != null;
    return jdbcTemplate.queryForObject(
        "INSERT INTO "
            + SCHEMA
            + ".alert (event_id, type, status, source, occurred_at, result, confirmed_by,"
            + " confirmed_at) VALUES (?, 'FALL_SUSPECT', ?, 'AUTO', ?, ?, ?, ?) RETURNING id",
        UUID.class,
        "V14-" + UUID.randomUUID(),
        status,
        Timestamp.from(CONFIRMED_AT.minusSeconds(60)),
        result,
        confirmed ? "N-V14" : null,
        confirmed ? Timestamp.from(CONFIRMED_AT) : null);
  }

  private Map<String, Object> row(UUID id) {
    return jdbcTemplate.queryForMap(
        "SELECT status, version FROM " + SCHEMA + ".alert WHERE id = ?", id);
  }

  private Instant closedAt(UUID id) {
    Timestamp closedAt =
        jdbcTemplate.queryForObject(
            "SELECT closed_at FROM " + SCHEMA + ".alert WHERE id = ?", Timestamp.class, id);
    return closedAt == null ? null : closedAt.toInstant();
  }
}
