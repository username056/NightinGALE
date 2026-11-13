package com.ssafy.nightingale.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.route.RouteRepository.JudgedTrip;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/**
 * 경로 판정 통합 테스트: 시연 데이터를 {@code position_log} 에 넣고 스캐너를 돌려 이동·판정이 만들어지는지, 조회·지도·평가 API 가 되는지 본다.
 *
 * <p>GMS 는 부르지 않는다. 판단하는 쪽을 계산된 사실만 보고 답하는 가짜로 바꿔 끼운다({@link RouteJudgmentService#useJudge}). 공용
 * 테스트 컨텍스트에서는 스캐너의 전용 스레드도 같이 돌고 있어, 가짜로 바꾼 뒤에 위치를 넣는다(누가 먼저 읽어도 결과가 같게).
 */
class RouteIntegrationTest extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private RouteScanner scanner;
  @Autowired private RouteJudgmentService judgmentService;
  @Autowired private RouteRepository repository;
  @Autowired private RouteJudge gmsJudge;
  @Autowired private TokenService tokenService;
  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;
  private UUID deviceId;
  private String tagCode;
  private String patientId;
  private Instant now;

  /** 계산된 사실만 보고 답한다: 처음 지나는 칸이 있으면 새 목적지, 되돌아섬이 있으면 왔다 갔다, 아니면 같음 */
  private static final RouteJudge FAKE =
      input -> {
        RouteFacts facts = input.facts();
        if (facts.newCells() > 0) {
          return new RouteJudge.Verdict(
              false,
              true,
              RouteDeviationType.NEW_DESTINATION,
              "복도",
              "평소 가지 않던 곳으로 이동함",
              List.of("newCells"),
              2,
              2,
              input.mapPng() != null,
              "fake");
        }
        if (facts.reversals() > 0) {
          return new RouteJudge.Verdict(
              false,
              true,
              RouteDeviationType.BACK_AND_FORTH,
              "복도",
              null, // 문구가 없으면 기본 문구를 쓴다
              List.of("reversals"),
              2,
              2,
              input.mapPng() != null,
              "fake");
        }
        return new RouteJudge.Verdict(
            false, false, null, null, null, List.of(), 2, 0, input.mapPng() != null, "fake");
      };

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    judgmentService.useJudge(FAKE);

    String suffix = UUID.randomUUID().toString().substring(0, 8);
    tagCode = "route-it-" + suffix;
    patientId = "P-RT-" + suffix;
    now = Instant.now();
    deviceId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO device (code, kind, board, ward_id)
            SELECT ?, 'patient_tag', 'demo', w.id FROM ward w WHERE w.code = 'ward-3'
            RETURNING id
            """,
            UUID.class,
            tagCode);
    jdbcTemplate.update(
        "INSERT INTO patient_link (emr_patient_id, device_id, linked_at) VALUES (?, ?, ?)",
        patientId,
        deviceId,
        utc(now.minus(Duration.ofDays(20))));

    // 한 트랜잭션으로 넣는다. 반만 들어간 상태를 스캐너가 읽지 않게
    List<TripPoint> points = RouteDemoData.allPoints(now);
    transactionTemplate.executeWithoutResult(
        tx ->
            jdbcTemplate.batchUpdate(
                """
                INSERT INTO position_log (device_id, measured_at, x_m, y_m, zone_id, state, source)
                VALUES (?, ?, ?, ?, ?, 'valid', 'REPLAY')
                """,
                points,
                500,
                (ps, p) -> {
                  ps.setObject(1, deviceId);
                  ps.setObject(2, utc(p.at()));
                  ps.setFloat(3, (float) p.x());
                  ps.setFloat(4, (float) p.y());
                  ps.setString(5, p.zoneId());
                }));

    EmrPatient patient =
        new EmrPatient(
            patientId,
            "ward-3",
            "시연OO",
            LocalDate.of(1941, 3, 2),
            "F",
            "221호",
            1,
            true,
            "가상 환자",
            LocalDate.of(2026, 10, 1),
            EmrPatientStatus.ADMITTED,
            now);
    given(emrPatientClient.find(patientId)).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted("ward-3")).willReturn(List.of(patient));
  }

  @AfterEach
  void cleanUp() {
    judgmentService.useJudge(gmsJudge);
    jdbcTemplate.update("DELETE FROM route_trip WHERE device_id = ?", deviceId);
    jdbcTemplate.update("DELETE FROM position_log WHERE device_id = ?", deviceId);
    jdbcTemplate.update("DELETE FROM patient_link WHERE device_id = ?", deviceId);
    jdbcTemplate.update("DELETE FROM device WHERE id = ?", deviceId);
  }

  @Test
  void demoDataBecomesTripsAndOnlyRecentUnusualOnesAreJudgedDifferent() throws Exception {
    scanUntilJudged();

    // 평소 14일의 이동이 만들어졌고, 24시간보다 오래된 이동에는 판정이 없다
    Integer tripCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM route_trip WHERE device_id = ?", Integer.class, deviceId);
    assertThat(tripCount).isGreaterThan(140);
    Integer oldJudged =
        jdbcTemplate.queryForObject(
            """
            SELECT count(*) FROM route_judgment j JOIN route_trip t ON t.id = j.trip_id
             WHERE t.device_id = ? AND t.ended_at < ?
            """,
            Integer.class,
            deviceId,
            utc(now.minus(Duration.ofHours(25))));
    assertThat(oldJudged).isZero();

    Map<String, List<TripPoint>> demo = RouteDemoData.materialize(now);
    JudgedTrip routine = tripStartedAt(demo.get(RouteDemoData.ROUTINE_TOILET));
    JudgedTrip otherRoom = tripStartedAt(demo.get(RouteDemoData.OTHER_ROOM));
    JudgedTrip backAndForth = tripStartedAt(demo.get(RouteDemoData.BACK_AND_FORTH));
    JudgedTrip nightStairs = tripStartedAt(demo.get(RouteDemoData.NIGHT_STAIRS));

    assertThat(routine.trip().emrPatientId()).isEqualTo(patientId);
    assertThat(routine.trip().replay()).isTrue();
    assertThat(routine.judgment().status()).isEqualTo(RouteStatus.ROUTINE);

    assertThat(nightStairs.trip().timeSlot()).isEqualTo(TimeSlot.NIGHT);
    assertThat(nightStairs.trip().toZone()).isEqualTo("stairs");
    assertThat(nightStairs.judgment().status()).isEqualTo(RouteStatus.DIFFERENT);
    assertThat(nightStairs.judgment().type()).isEqualTo(RouteDeviationType.NEW_DESTINATION);
    assertThat(nightStairs.judgment().withImage()).as("3병동 배치로 지도 그림을 그렸다").isTrue();

    assertThat(otherRoom.trip().toZone()).isEqualTo("room-303");
    assertThat(otherRoom.judgment().status()).isEqualTo(RouteStatus.DIFFERENT);
    // 먼저 "다름"으로 판정된 새벽 이동은 평소 기록에서 빠져, 비상계단이 평소 목적지로 잡히지 않는다
    assertThat(otherRoom.judgment().facts().usualDestinations())
        .extracting(RouteFacts.Destination::zone)
        .contains("toilet")
        .doesNotContain("stairs");

    assertThat(backAndForth.judgment().status()).isEqualTo(RouteStatus.DIFFERENT);
    assertThat(backAndForth.judgment().type()).isEqualTo(RouteDeviationType.BACK_AND_FORTH);
    assertThat(backAndForth.judgment().note())
        .as("GMS 문구가 없으면 종류의 기본 문구")
        .isEqualTo(RouteDeviationType.BACK_AND_FORTH.label());

    // 조회: 다른 것만
    String token = nurseToken();
    mockMvc
        .perform(
            get("/api/patients/{id}/routes", patientId)
                .param("onlyDifferent", "true")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.emrPatientId").value(patientId))
        .andExpect(jsonPath("$.trips[0].status").value("different"))
        .andExpect(jsonPath("$.trips[?(@.type == 'back_and_forth')]").isNotEmpty())
        .andExpect(jsonPath("$.trips[?(@.status != 'different')]").isEmpty());

    // 지도 그림
    mockMvc
        .perform(
            get("/api/patients/{id}/routes/{trip}/map", patientId, nightStairs.trip().id())
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.IMAGE_PNG));

    // 간호사 평가: "원래 그럼"으로 평가하면 그 이동은 평소 기록에 다시 들어간다
    mockMvc
        .perform(
            post("/api/patients/{id}/routes/{trip}/label", patientId, otherRoom.trip().id())
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"usual\",\"note\":\"옆 병실 환자와 자주 이야기함\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nurseLabel").value("usual"))
        .andExpect(jsonPath("$.nurseNote").value("옆 병실 환자와 자주 이야기함"));
    List<Trip> history =
        repository.findHistory(deviceId, now.minus(Duration.ofDays(1)), now.plusSeconds(1));
    assertThat(history).extracting(Trip::id).contains(otherRoom.trip().id());
    assertThat(history).extracting(Trip::id).doesNotContain(nightStairs.trip().id());
    assertThat(repository.recentLabeled(patientId, 5)).hasSize(1);
  }

  @Test
  void apiRejectsOtherPatientsTripsAndBadInput() throws Exception {
    scanUntilJudged();
    String token = nurseToken();
    UUID tripId =
        tripStartedAt(RouteDemoData.materialize(now).get(RouteDemoData.OTHER_ROOM)).trip().id();

    mockMvc
        .perform(get("/api/patients/{id}/routes", patientId))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            get("/api/patients/{id}/routes", patientId)
                .param("days", "15")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            get("/api/patients/{id}/routes", "P-NOBODY").header("Authorization", "Bearer " + token))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            get("/api/patients/{id}/routes/{trip}/map", patientId, UUID.randomUUID())
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            post("/api/patients/{id}/routes/{trip}/label", patientId, tripId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"label\":\"maybe\"}"))
        .andExpect(status().isBadRequest());
  }

  /** 한 바퀴에 판정하는 수에 상한이 있어, 남은 것이 없을 때까지 돌린다 */
  private void scanUntilJudged() {
    Instant scanAt = Instant.now();
    for (int i = 0; i < 40; i++) {
      scanner.scanOnce(scanAt);
      Integer pending =
          jdbcTemplate.queryForObject(
              """
              SELECT count(*) FROM route_trip t LEFT JOIN route_judgment j ON j.trip_id = t.id
               WHERE t.device_id = ? AND j.id IS NULL AND t.ended_at >= ?
              """,
              Integer.class,
              deviceId,
              utc(scanAt.minus(Duration.ofHours(24))));
      Integer trips =
          jdbcTemplate.queryForObject(
              "SELECT count(*) FROM route_trip WHERE device_id = ?", Integer.class, deviceId);
      if (trips != null && trips > 0 && pending != null && pending == 0) {
        return;
      }
    }
    throw new AssertionError("이동이 판정되지 않았다");
  }

  /** 그 시연 이동의 출발 시각으로 저장된 이동을 찾는다 */
  private JudgedTrip tripStartedAt(List<TripPoint> demoTrip) {
    UUID tripId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM route_trip WHERE device_id = ? AND started_at = ?",
            UUID.class,
            deviceId,
            utc(demoTrip.get(0).at()));
    JudgedTrip found = repository.findJudged(tripId).orElseThrow();
    assertThat(found.judgment()).as("최근 이동은 판정이 있다").isNotNull();
    return found;
  }

  private String nurseToken() {
    return tokenService
        .issue(
            new NurseRef("RT-" + UUID.randomUUID(), "테스트 간호사", "NURSE", "ward-3", Shift.DAY), now)
        .value();
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
