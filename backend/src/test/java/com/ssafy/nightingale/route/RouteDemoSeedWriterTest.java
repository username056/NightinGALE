package com.ssafy.nightingale.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 서버에 넣는 시연 데이터 SQL 을 만든다. 결과는 {@code build/route-demo/seed_route_demo.sql}.
 *
 * <p>저장소의 {@code backend/tools/route_demo/seed_route_demo.sql} 은 이 결과를 그대로 복사한 것이다. {@link
 * RouteDemoData} 를 고치면 다시 복사한다.
 */
class RouteDemoSeedWriterTest {

  static final Path OUT = Path.of("build", "route-demo", "seed_route_demo.sql");

  @Test
  void writesSeedSql() throws IOException {
    String sql = RouteDemoData.seedSql();

    Files.createDirectories(OUT.getParent());
    Files.writeString(OUT, sql, StandardCharsets.UTF_8);

    long points = RouteDemoData.trips().stream().mapToLong(t -> t.points().size()).sum();
    long valueRows = sql.lines().filter(line -> line.startsWith("('")).count();
    assertThat(valueRows).isEqualTo(points);
    assertThat(points).isBetween(3000L, 8000L);
    assertThat(sql)
        .contains("\\set ON_ERROR_STOP on")
        .contains("INSERT INTO position_log")
        .contains("'REPLAY'")
        .contains(":'tag'")
        .contains(":'patient'")
        .doesNotContain("%d");
    // 좌표·시각이 숫자로만 들어갔는지(로캘에 따라 소수점이 쉼표로 바뀌지 않게)
    assertThat(sql.lines().filter(line -> line.startsWith("('")).findFirst().orElseThrow())
        .matches(
            "\\('[HRN]',\\d+,\\d+,\\d+,-?\\d+\\.\\d{2},-?\\d+\\.\\d{2},('[a-z0-9-]+'|NULL)\\)[,;]");
  }

  /** 시연 이동은 넣는 시각과 상관없이 과거에 놓인다(미래 시각의 위치는 판정되지 않는다) */
  @Test
  void demoPointsAreAlwaysInThePast() {
    for (String now :
        new String[] {
          "2026-11-13T05:00:00Z", // 14:00
          "2026-11-12T18:20:00Z", // 03:20 (새벽 시연 이동은 어제 것)
          "2026-11-12T19:00:00Z", // 04:00
          "2026-11-12T15:00:30Z" // 00:00:30
        }) {
      java.time.Instant at = java.time.Instant.parse(now);
      assertThat(RouteDemoData.allPoints(at))
          .as(now)
          .allMatch(p -> p.at().isBefore(at.minusSeconds(60)));
    }
  }
}
