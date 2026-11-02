package com.ssafy.nightingale.fall;

import static com.ssafy.nightingale.fall.SensorBatchJson.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * FD-01 가속도 묶음 수신: 저장·중복·재부팅·ACK·인증. 태그는 V4 마이그레이션의 기본 태그, 테스트마다 새 bootId 를 써서 서로 섞이지 않는다. test
 * 프로파일은 AI 주소가 없어 판정은 하지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class SensorBatchApiTest {

  private static final String PATH = "/api/internal/sensor-batches";
  private static final String GATEWAY_KEY = "test-gateway-service-key";
  private static final String REPLAY_KEY = "test-replay-service-key";
  private static final String TAG = "patient-tag-01";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;

  private MockMvc mockMvc;
  private String bootId;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    bootId = UUID.randomUUID().toString();
  }

  @Test
  void newSamplesAreStoredAsOneRowAndAcked() throws Exception {
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].tagId").value(TAG))
        .andExpect(jsonPath("$.results[0].status").value("STORED"))
        .andExpect(jsonPath("$.results[0].inserted").value(50))
        .andExpect(jsonPath("$.results[0].duplicates").value(0))
        .andExpect(jsonPath("$.results[0].ackSeq").value(50));

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            """
            SELECT seq_from, seq_to, sample_count, cardinality(ax_g) AS n, placement, range_g,
                   source, gateway_id, measured_at
              FROM accel_batch WHERE boot_id = ?
            """,
            bootId);
    assertThat(row)
        .containsEntry("seq_from", 1L)
        .containsEntry("seq_to", 50L)
        .containsEntry("sample_count", 50)
        .containsEntry("n", 50)
        .containsEntry("placement", "chest_left")
        .containsEntry("source", "AUTO")
        .containsEntry("gateway_id", "c33-01")
        .containsEntry("measured_at", null);
    Integer battery =
        jdbcTemplate.queryForObject(
            "SELECT battery_pct FROM device WHERE code = ?", Integer.class, TAG);
    assertThat(battery).isEqualTo(87);
  }

  @Test
  void resentBatchIsAckedWithoutStoringTwice() throws Exception {
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50)).andExpect(status().isOk());

    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("STORED"))
        .andExpect(jsonPath("$.results[0].inserted").value(0))
        .andExpect(jsonPath("$.results[0].duplicates").value(50))
        .andExpect(jsonPath("$.results[0].ackSeq").value(50));

    assertThat(rowCount()).isEqualTo(1);
  }

  @Test
  void overlappingBatchStoresOnlyTheNewSamples() throws Exception {
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50)).andExpect(status().isOk());

    // 게이트웨이가 41~90 으로 다시 묶어 보냄
    send(GATEWAY_KEY, batch(TAG, bootId, 41, 50))
        .andExpect(jsonPath("$.results[0].inserted").value(40))
        .andExpect(jsonPath("$.results[0].duplicates").value(10));

    List<Long> firstSeqs =
        jdbcTemplate.queryForList(
            "SELECT seq_from FROM accel_batch WHERE boot_id = ? ORDER BY seq_from",
            Long.class,
            bootId);
    assertThat(firstSeqs).containsExactly(1L, 51L);
  }

  @Test
  void rebootStartsSequenceNumbersOverUnderANewBootId() throws Exception {
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50)).andExpect(status().isOk());
    String rebooted = UUID.randomUUID().toString();

    send(GATEWAY_KEY, batch(TAG, rebooted, 1, 50))
        .andExpect(jsonPath("$.results[0].inserted").value(50));
  }

  @Test
  void syncedGatewayClockGivesTheFirstSampleTime() throws Exception {
    // 마지막 샘플(50번, 태그 1000ms)을 05:00:01Z 에 받음 → 첫 샘플(1번, 20ms)은 980ms 앞
    long lastRxAt = Instant.parse("2026-11-03T05:00:01Z").toEpochMilli();
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 50, true, lastRxAt)).andExpect(status().isOk());

    Instant measuredAt =
        jdbcTemplate.queryForObject(
            "SELECT measured_at FROM accel_batch WHERE boot_id = ?", Instant.class, bootId);
    assertThat(measuredAt).isEqualTo(Instant.parse("2026-11-03T05:00:00.020Z"));
  }

  @Test
  void batteryIsOptional() throws Exception {
    String body =
        """
        {"gatewayId": "c33-01", "clockSynced": false,
         "accel": [{"tagId": "patient-tag-03", "bootId": "%s", "placement": "chest_left", "rangeG": 8,
                    "samples": [{"seq": 1, "tMs": 20, "ax": 0, "ay": 0, "az": 1}]}]}
        """
            .formatted(bootId);

    send(GATEWAY_KEY, body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("STORED"));

    Instant lastSeen =
        jdbcTemplate.queryForObject(
            "SELECT last_seen_at FROM device WHERE code = 'patient-tag-03'", Instant.class);
    assertThat(lastSeen).isNotNull();
  }

  @Test
  void unknownTagIsAckedButNotStored() throws Exception {
    send(GATEWAY_KEY, batch("patient-tag-99", bootId, 1, 10))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("UNKNOWN_DEVICE"))
        .andExpect(jsonPath("$.results[0].ackSeq").value(10));

    assertThat(rowCount()).isZero();
  }

  @Test
  void samplesOutOfOrderAreRejectedForThatTag() throws Exception {
    String body =
        """
        {"gatewayId": "c33-01", "clockSynced": false,
         "accel": [{"tagId": "%s", "bootId": "%s", "placement": "chest_left", "rangeG": 8,
                    "samples": [{"seq": 2, "tMs": 40, "ax": 0, "ay": 0, "az": 1},
                                {"seq": 1, "tMs": 20, "ax": 0, "ay": 0, "az": 1}]}]}
        """
            .formatted(TAG, bootId);

    send(GATEWAY_KEY, body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("INVALID"))
        .andExpect(jsonPath("$.results[0].ackSeq").value(1));

    assertThat(rowCount()).isZero();
  }

  @Test
  void overTheLimitOnlyTheFirstPartIsTakenAndTheRestIsResent() throws Exception {
    send(GATEWAY_KEY, batch(TAG, bootId, 1, 520))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("TRUNCATED"))
        .andExpect(jsonPath("$.results[0].inserted").value(500))
        .andExpect(jsonPath("$.results[0].ackSeq").value(500));

    // 게이트웨이는 ackSeq 다음(501~)부터 다시 보낸다
    send(GATEWAY_KEY, batch(TAG, bootId, 501, 20))
        .andExpect(jsonPath("$.results[0].status").value("STORED"))
        .andExpect(jsonPath("$.results[0].inserted").value(20));

    assertThat(storedSamples()).isEqualTo(520);
  }

  @Test
  void overlappingBatchesArrivingAtTheSameTimeAreStoredOnce() throws Exception {
    // 게이트웨이가 직렬 전송을 어겨도 같은 샘플이 두 번 저장되지 않는다(태그·부팅별 잠금)
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<?> a = pool.submit(() -> send(GATEWAY_KEY, batch(TAG, bootId, 1, 50)));
      Future<?> b = pool.submit(() -> send(GATEWAY_KEY, batch(TAG, bootId, 26, 50)));
      a.get(10, TimeUnit.SECONDS);
      b.get(10, TimeUnit.SECONDS);
    } finally {
      pool.shutdown();
    }

    assertThat(storedSamples()).isEqualTo(75);
    Integer distinct =
        jdbcTemplate.queryForObject(
            "SELECT count(DISTINCT s) FROM accel_batch b, unnest(b.seq) AS s WHERE boot_id = ?",
            Integer.class,
            bootId);
    assertThat(distinct).isEqualTo(75);
  }

  @Test
  void callingWithoutAServiceKeyIsUnauthorized() throws Exception {
    mockMvc
        .perform(
            post(PATH).contentType(MediaType.APPLICATION_JSON).content(batch(TAG, bootId, 1, 1)))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void otherServicesCannotSendAccel() throws Exception {
    send(REPLAY_KEY, batch(TAG, bootId, 1, 1)).andExpect(status().isForbidden());
  }

  @Test
  void replayToolUsesTheDevPathAndIsStoredAsReplay() throws Exception {
    mockMvc
        .perform(
            post("/api/internal/dev/sensor-batches")
                .header("X-Service-Key", REPLAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(batch(TAG, bootId, 1, 10)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].inserted").value(10));

    String source =
        jdbcTemplate.queryForObject(
            "SELECT source FROM accel_batch WHERE boot_id = ?", String.class, bootId);
    assertThat(source).isEqualTo("REPLAY");
  }

  private ResultActions send(String serviceKey, String body) throws Exception {
    return mockMvc.perform(
        post(PATH)
            .header("X-Service-Key", serviceKey)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  /** 이 부팅으로 저장된 샘플 수(행마다 샘플 수 합) */
  private int storedSamples() {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(sum(sample_count), 0) FROM accel_batch WHERE boot_id = ?",
        Integer.class,
        bootId);
  }

  private int rowCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM accel_batch WHERE boot_id = ?", Integer.class, bootId);
  }
}
