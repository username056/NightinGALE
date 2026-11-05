package com.ssafy.nightingale.fall.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 보관 기간(기본 5분)이 지난 가속도 행만 지우는지. 태그는 V4 마이그레이션의 기본 태그, 부팅 ID 는 테스트마다 새로 만든다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AccelRetentionJobTest {

  private static final String TAG = "patient-tag-01";

  @Autowired private AccelRetentionJob job;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void deletesOnlyRowsReceivedBeforeRetention() {
    Instant now = Instant.now();
    String oldBoot = UUID.randomUUID().toString();
    String recentBoot = UUID.randomUUID().toString();
    insertRow(oldBoot, now.minus(Duration.ofMinutes(6)));
    insertRow(recentBoot, now.minus(Duration.ofMinutes(4)));

    int deleted = job.purge(now);

    assertThat(deleted).isGreaterThanOrEqualTo(1);
    assertThat(rows(oldBoot)).isZero();
    assertThat(rows(recentBoot)).isEqualTo(1);
  }

  private void insertRow(String bootId, Instant receivedAt) {
    jdbcTemplate.update(
        """
        INSERT INTO accel_batch (device_id, boot_id, seq_from, seq_to, sample_count, seq, t_ms,
                                 ax_g, ay_g, az_g, range_g, placement, received_at, source)
        SELECT id, ?, 1, 1, 1, '{1}', '{20}', '{0}', '{0}', '{1}', 8, 'chest_left', ?, 'AUTO'
          FROM device WHERE code = ?
        """,
        bootId, receivedAt.atOffset(ZoneOffset.UTC), TAG);
  }

  private int rows(String bootId) {
    Integer n =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM accel_batch WHERE boot_id = ?", Integer.class, bootId);
    return n == null ? 0 : n;
  }
}
