package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.charting.dto.VisitPayload;
import com.ssafy.nightingale.charting.service.VisitService;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.SafetyMessageTypes;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/**
 * VIS-01 방문 저장·종료와 경보 첫 도착·현장 확인 표시
 *
 * <ul>
 *   <li>같은 간호사가 여러 환자 방문을 동시에 열 수 있고, 같은 환자는 열린 방문 하나
 *   <li>태그에 환자가 없어도 방문은 열림(녹음이 방문에 묶여 있음). 도착 기록·visit.changed 없음
 *   <li>방문 시작이 그 환자의 열린 경보에 첫 도착을 남김(뒤에 온 간호사는 덮어쓰지 않음)
 *   <li>종료는 본인만, 재전송 안전. 30분 넘게 열린 방문은 TIMEOUT
 *   <li>현장 확인은 막지 않고, 확인 간호사의 방문 기록 여부를 남김
 * </ul>
 */
class VisitApiTest extends AbstractIntegrationTest {

  private static final String WARD = "ward-3";
  private static final String EVENT_PREFIX = "T-VIS-";
  private static final String STAFF_PREFIX = "N-VIS-";

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private AlertService alertService;
  @Autowired private VisitService visitService;
  @Autowired private ObjectMapper objectMapper;

  private MockMvc mockMvc;
  private String nurseA;
  private String nurseB;
  private String tagA;
  private String tagB;
  private String patientA;
  private String patientB;

  @BeforeEach
  void setUp() throws Exception {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    nurseA = STAFF_PREFIX + "A-" + suffix;
    nurseB = STAFF_PREFIX + "B-" + suffix;
    tagA = "vis-tag-a-" + suffix;
    tagB = "vis-tag-b-" + suffix;
    patientA = "P-VIS-A-" + suffix;
    patientB = "P-VIS-B-" + suffix;
    registerTag(tagA);
    registerTag(tagB);
    patientLinkService.link(tagA, patientA);
    patientLinkService.link(tagB, patientB);
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update("DELETE FROM alert WHERE event_id LIKE ?", EVENT_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM visit WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update(
        "DELETE FROM patient_link WHERE device_id IN (SELECT id FROM device WHERE code LIKE ?)",
        "vis-tag-%");
    jdbcTemplate.update("DELETE FROM device WHERE code LIKE ?", "vis-tag-%");
  }

  @Test
  void startStoresTheVisitRecordsFirstArrivalAndAnnouncesBoth() throws Exception {
    UUID alertId = alert(patientA, Instant.now().minusSeconds(60));
    Instant startedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    Instant before = Instant.now().minusMillis(1);
    clearInvocations(realtimePublisher);

    String visitId =
        id(
            start(nurseA, tagA, startedAt)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientId").value(patientA))
                .andReturn());

    Map<String, Object> visit = visitRow(UUID.fromString(visitId));
    assertThat(visit)
        .containsEntry("staff_id", nurseA)
        .containsEntry("emr_patient_id", patientA)
        .containsEntry("tag_id", tagA)
        .containsEntry("ward_id", WARD)
        .containsEntry("source", "AUTO");
    assertThat(visit.get("ended_at")).isNull();
    Map<String, Object> alert = alertRow(alertId);
    assertThat(alert).containsEntry("arrived_by", nurseA).containsEntry("version", 1);
    // 도착 시각은 폰 시각(startedAt)이 아니라 서버가 받은 시각
    assertThat(((Timestamp) alert.get("arrived_at")).toInstant())
        .isBetween(before, Instant.now().plusMillis(1));

    verify(realtimePublisher)
        .broadcast(
            eq(WARD),
            eq(ChartingMessageTypes.VISIT_CHANGED),
            argThat(
                p ->
                    p instanceof VisitPayload v
                        && visitId.equals(v.id().toString())
                        && patientA.equals(v.emrPatientId())
                        && "uwb".equals(v.method())
                        && v.endedAt() == null));
    verify(realtimePublisher)
        .broadcast(
            eq(WARD),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                p ->
                    p instanceof SafetyEventPayload e
                        && alertId.equals(e.id())
                        && nurseA.equals(e.arrivedBy())));
  }

  /** 오경보로 이미 닫힌 경보에는 뒤늦게 도착을 남기지 않는다 */
  @Test
  void aClosedAlertDoesNotGetAnArrival() throws Exception {
    UUID alertId = alert(patientA, Instant.now().minusSeconds(60));
    confirm(alertId, nurseB, "NOT_FALL").andExpect(status().isOk());

    start(nurseA, tagA, Instant.now()).andExpect(status().isCreated());

    assertThat(alertRow(alertId).get("arrived_by")).isNull();
  }

  /** 앱은 30 cm 에 10초 머문 뒤 방문을 연다. 그 전에 누른 확인도 2분 안에 방문이 잡히면 현장 확인으로 잇는다 */
  @Test
  void aVisitRegisteredRightAfterTheConfirmationIsLinked() throws Exception {
    UUID alertId = alert(patientA, Instant.now().minusSeconds(60));
    confirm(alertId, nurseA, "FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedOnSite").value(false));
    clearInvocations(realtimePublisher);

    String visitId = id(start(nurseA, tagA, Instant.now()).andReturn());

    Map<String, Object> alert = alertRow(alertId);
    assertThat(alert.get("confirm_visit_id")).hasToString(visitId);
    assertThat(alert).containsEntry("arrived_by", nurseA);
    verify(realtimePublisher, times(1))
        .broadcast(
            eq(WARD),
            eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED),
            argThat(
                p ->
                    p instanceof SafetyEventPayload e
                        && alertId.equals(e.id())
                        && Boolean.TRUE.equals(e.confirmedOnSite())));
  }

  /** 다른 간호사의 방문은 이 확인의 근거가 되지 않는다 */
  @Test
  void anotherNursesVisitIsNotLinkedToTheConfirmation() throws Exception {
    UUID alertId = alert(patientA, Instant.now().minusSeconds(60));
    confirm(alertId, nurseA, "FALL").andExpect(status().isOk());

    start(nurseB, tagA, Instant.now()).andExpect(status().isCreated());

    assertThat(alertRow(alertId).get("confirm_visit_id")).isNull();
  }

  @Test
  void aLaterNurseDoesNotOverwriteTheFirstArrival() throws Exception {
    UUID alertId = alert(patientA, Instant.now().minusSeconds(60));
    start(nurseA, tagA, Instant.now().minusSeconds(30)).andExpect(status().isCreated());

    start(nurseB, tagA, Instant.now()).andExpect(status().isCreated());

    assertThat(alertRow(alertId)).containsEntry("arrived_by", nurseA).containsEntry("version", 1);
  }

  /** 라운딩: 한 간호사가 여러 환자 방문을 열어 둔 채로 다닐 수 있다 */
  @Test
  void oneNurseCanKeepVisitsWithSeveralPatientsOpen() throws Exception {
    String first = id(start(nurseA, tagA, Instant.now().minusSeconds(30)).andReturn());
    String second = id(start(nurseA, tagB, Instant.now()).andReturn());

    assertThat(second).isNotEqualTo(first);
    assertThat(visitRow(UUID.fromString(first)).get("ended_at")).isNull();
    assertThat(visitRow(UUID.fromString(second)).get("ended_at")).isNull();
  }

  /** 같은 환자 재전송은 열린 방문을 그대로 돌려주고 알림도 다시 보내지 않는다 */
  @Test
  void startingTheSamePatientAgainReturnsTheOpenVisit() throws Exception {
    String first = id(start(nurseA, tagA, Instant.now().minusSeconds(30)).andReturn());
    clearInvocations(realtimePublisher);

    String again =
        id(start(nurseA, tagA, Instant.now()).andExpect(status().isCreated()).andReturn());

    assertThat(again).isEqualTo(first);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM visit WHERE staff_id = ?", Integer.class, nurseA))
        .isEqualTo(1);
    verify(realtimePublisher, never())
        .broadcast(eq(WARD), eq(ChartingMessageTypes.VISIT_CHANGED), any());
  }

  /** 미등록·미연결 태그도 방문은 연다. 환자를 모르니 도착 기록·실시간 알림은 없고, 같은 태그 재전송은 같은 방문 */
  @Test
  void tagsWithoutPatientStillOpenAVisit() throws Exception {
    UUID alertId = alert(patientB, Instant.now().minusSeconds(60));
    patientLinkService.unlink(tagB);
    String unknownTag = "vis-tag-unknown-" + UUID.randomUUID().toString().substring(0, 8);
    clearInvocations(realtimePublisher);

    String unlinked =
        id(
            start(nurseA, tagB, Instant.now().minusSeconds(10))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientId").doesNotExist())
                .andReturn());
    String again =
        id(start(nurseA, tagB, Instant.now()).andExpect(status().isCreated()).andReturn());
    String unknown =
        id(start(nurseA, unknownTag, Instant.now()).andExpect(status().isCreated()).andReturn());

    assertThat(again).isEqualTo(unlinked);
    assertThat(unknown).isNotEqualTo(unlinked);
    assertThat(visitRow(UUID.fromString(unlinked)).get("emr_patient_id")).isNull();
    assertThat(alertRow(alertId).get("arrived_by")).isNull();
    verify(realtimePublisher, never())
        .broadcast(eq(WARD), eq(ChartingMessageTypes.VISIT_CHANGED), any());

    end(nurseA, unlinked, Instant.now()).andExpect(status().isOk());
    assertThat(visitRow(UUID.fromString(unlinked))).containsEntry("end_type", "REQUESTED");
  }

  @Test
  void endIsOwnerOnlyAndSafeToRepeat() throws Exception {
    Instant startedAt = Instant.now().minusSeconds(90).truncatedTo(ChronoUnit.SECONDS);
    String visitId = id(start(nurseA, tagA, startedAt).andReturn());

    end(nurseB, visitId, startedAt.plusSeconds(60))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("VISIT_NOT_OWNED"));
    clearInvocations(realtimePublisher);

    end(nurseA, visitId, startedAt.plusSeconds(60))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.durationSec").value(60));
    end(nurseA, visitId, startedAt.plusSeconds(120))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.durationSec").value(60));

    assertThat(visitRow(UUID.fromString(visitId))).containsEntry("end_type", "REQUESTED");
    verify(realtimePublisher, times(1))
        .broadcast(eq(WARD), eq(ChartingMessageTypes.VISIT_CHANGED), any());
    end(nurseA, UUID.randomUUID().toString(), Instant.now())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("VISIT_NOT_FOUND"));
  }

  @Test
  void visitsOpenLongerThanMaxDurationAreClosedAsTimeout() throws Exception {
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    Instant oldStart = now.minus(Duration.ofMinutes(31));
    String old = id(start(nurseA, tagA, oldStart).andReturn());
    String recent = id(start(nurseA, tagB, now.minusSeconds(60)).andReturn());

    visitService.closeExpired(now);

    Map<String, Object> closed = visitRow(UUID.fromString(old));
    assertThat(closed).containsEntry("end_type", "TIMEOUT");
    assertThat(((Timestamp) closed.get("ended_at")).toInstant())
        .isEqualTo(oldStart.plus(Duration.ofMinutes(30)));
    assertThat(visitRow(UUID.fromString(recent)).get("ended_at")).isNull();
  }

  /** 확인은 막지 않는다. 확인 간호사가 경보 뒤 그 환자 곁에 있었는지만 남긴다 */
  @Test
  void confirmRecordsWhetherTheConfirmingNurseVisitedThePatient() throws Exception {
    UUID visited = alert(patientA, Instant.now().minusSeconds(60));
    UUID notVisited = alert(patientB, Instant.now().minusSeconds(60));
    start(nurseA, tagA, Instant.now().minusSeconds(30)).andExpect(status().isCreated());

    confirm(visited, nurseA, "FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedOnSite").value(true));
    confirm(notVisited, nurseA, "NOT_FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedOnSite").value(false));

    assertThat(alertRow(visited).get("confirm_visit_id")).isNotNull();
    assertThat(alertRow(notVisited).get("confirm_visit_id")).isNull();
  }

  /** 경보 전에 끝난 방문은 현장 확인으로 치지 않는다 */
  @Test
  void aVisitThatEndedBeforeTheAlertDoesNotCount() throws Exception {
    Instant visitStart = Instant.now().minusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
    String visitId = id(start(nurseA, tagA, visitStart).andReturn());
    end(nurseA, visitId, visitStart.plusSeconds(60)).andExpect(status().isOk());
    UUID alertId = alert(patientA, Instant.now().minusSeconds(30));

    confirm(alertId, nurseA, "FALL").andExpect(jsonPath("$.confirmedOnSite").value(false));
  }

  @Test
  void lastVisitsInWardKeepTheLatestVisitPerPatient() throws Exception {
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    String older = id(start(nurseA, tagA, now.minusSeconds(120)).andReturn());
    end(nurseA, older, now.minusSeconds(90)).andExpect(status().isOk());
    String latest = id(start(nurseB, tagA, now.minusSeconds(30)).andReturn());

    List<VisitPayload> last =
        visitService.lastVisitsInWard(WARD).stream()
            .filter(v -> patientA.equals(v.emrPatientId()))
            .toList();

    assertThat(last).extracting(v -> v.id().toString()).containsExactly(latest);
  }

  // ---- 도우미 ----

  private void registerTag(String code) throws Exception {
    mockMvc
        .perform(
            post("/api/devices")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"deviceId\": \"%s\", \"kind\": \"patient_tag\", \"wardId\": \"%s\"}"
                        .formatted(code, WARD)))
        .andExpect(status().isCreated());
  }

  private UUID alert(String patientId, Instant occurredAt) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                AlertType.FALL_SUSPECT,
                Source.AUTO,
                "vis-tag",
                patientId,
                WARD,
                "305호",
                2,
                true,
                null,
                occurredAt,
                Map.of()))
        .alertId();
  }

  private ResultActions start(String staffId, String tagId, Instant startedAt) throws Exception {
    return mockMvc.perform(
        post("/api/visits")
            .header("Authorization", bearer(staffId))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"tagId\": \"%s\", \"startedAt\": \"%s\", \"source\": \"AUTO\"}"
                    .formatted(tagId, startedAt)));
  }

  private ResultActions end(String staffId, String visitId, Instant endedAt) throws Exception {
    return mockMvc.perform(
        post("/api/visits/" + visitId + "/end")
            .header("Authorization", bearer(staffId))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"endedAt\": \"%s\"}".formatted(endedAt)));
  }

  private ResultActions confirm(UUID alertId, String staffId, String result) throws Exception {
    return mockMvc.perform(
        post("/api/alerts/" + alertId + "/confirm")
            .header("Authorization", bearer(staffId))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"result\":\"" + result + "\"}"));
  }

  private String id(MvcResult result) throws Exception {
    return objectMapper
        .readTree(result.getResponse().getContentAsString())
        .get("visitId")
        .asString();
  }

  private Map<String, Object> visitRow(UUID visitId) {
    return jdbcTemplate.queryForMap(
        "SELECT staff_id, emr_patient_id, tag_id, ward_id, source, ended_at, end_type"
            + " FROM visit WHERE id = ?",
        visitId);
  }

  private Map<String, Object> alertRow(UUID alertId) {
    return jdbcTemplate.queryForMap(
        "SELECT arrived_at, arrived_by, version, confirm_visit_id FROM alert WHERE id = ?",
        alertId);
  }

  private String bearer(String staffId) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef(staffId, "간호사 " + staffId, "NURSE", WARD, Shift.DAY), Instant.now())
            .value();
  }
}
