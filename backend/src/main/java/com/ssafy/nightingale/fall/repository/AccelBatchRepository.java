package com.ssafy.nightingale.fall.repository;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.fall.detect.Sample;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@code accel_batch} 읽기·쓰기. 축별 배열 컬럼이라 JPA 대신 SQL 로 다룬다. */
@Repository
@RequiredArgsConstructor
public class AccelBatchRepository {

  private static final String INSERT =
      """
      INSERT INTO accel_batch (device_id, boot_id, seq_from, seq_to, sample_count, seq, t_ms,
                               ax_g, ay_g, az_g, range_g, placement, measured_at, received_at,
                               gateway_id, source)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      """;

  private final JdbcTemplate jdbcTemplate;

  /**
   * 그 태그·부팅의 저장을 트랜잭션이 끝날 때까지 하나씩 하게 잠근다. 일부만 겹치는 묶음 둘이 동시에 들어와도 같은 샘플이 두 번 저장되지 않는다 (같은 첫 순번은 유일
   * 제약이 막지만 일부 겹침은 못 막는다).
   */
  public void lockBoot(UUID deviceId, String bootId) {
    jdbcTemplate.query(
        "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
        rs -> null,
        deviceId + ":" + bootId);
  }

  /** 그 태그·부팅에서 {@code from}~{@code to} 사이 이미 저장한 순번 */
  public Set<Long> findStoredSeqs(UUID deviceId, String bootId, long from, long to) {
    return new HashSet<>(
        jdbcTemplate.queryForList(
            """
            SELECT s
              FROM accel_batch b, unnest(b.seq) AS s
             WHERE b.device_id = ? AND b.boot_id = ?
               AND b.seq_from <= ? AND b.seq_to >= ?
               AND s BETWEEN ? AND ?
            """,
            Long.class,
            deviceId,
            bootId,
            to,
            from,
            from,
            to));
  }

  /**
   * 한 행으로 저장한다.
   *
   * @param samples 비어 있지 않고 순번 오름차순
   * @param measuredAt 첫 샘플의 공통 시각. 모르면 null
   * @throws org.springframework.dao.DuplicateKeyException 같은 첫 순번 행이 이미 있으면(동시 유입)
   */
  public void insert(
      UUID deviceId,
      String bootId,
      List<Sample> samples,
      int rangeG,
      String placement,
      Instant measuredAt,
      Instant receivedAt,
      String gatewayId,
      Source source) {
    jdbcTemplate.update(
        connection -> {
          PreparedStatement ps = connection.prepareStatement(INSERT);
          int n = samples.size();
          ps.setObject(1, deviceId);
          ps.setString(2, bootId);
          ps.setLong(3, samples.getFirst().seq());
          ps.setLong(4, samples.getLast().seq());
          ps.setShort(5, (short) n);
          ps.setArray(6, bigintArray(connection, samples.stream().map(Sample::seq).toList()));
          ps.setArray(7, bigintArray(connection, samples.stream().map(Sample::tMs).toList()));
          ps.setArray(8, realArray(connection, samples.stream().map(Sample::ax).toList()));
          ps.setArray(9, realArray(connection, samples.stream().map(Sample::ay).toList()));
          ps.setArray(10, realArray(connection, samples.stream().map(Sample::az).toList()));
          ps.setShort(11, (short) rangeG);
          ps.setString(12, placement);
          ps.setObject(13, measuredAt == null ? null : utc(measuredAt));
          ps.setObject(14, utc(receivedAt));
          ps.setString(15, gatewayId);
          ps.setString(16, source.name());
          return ps;
        });
  }

  /**
   * 서버가 {@code before} 보다 먼저 받은 행을 지운다(보관 기간이 지난 원시값).
   *
   * @return 지운 행 수
   */
  public int deleteReceivedBefore(Instant before) {
    return jdbcTemplate.update("DELETE FROM accel_batch WHERE received_at < ?", utc(before));
  }

  private static java.sql.Array bigintArray(Connection connection, List<Long> values)
      throws SQLException {
    return connection.createArrayOf("int8", values.toArray());
  }

  private static java.sql.Array realArray(Connection connection, List<Double> values)
      throws SQLException {
    return connection.createArrayOf(
        "float4", values.stream().map(Double::floatValue).toArray(Float[]::new));
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
