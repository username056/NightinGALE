package com.ssafy.nightingale.ward;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import com.ssafy.nightingale.safety.AlertCreateCommand;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertType;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 병동 스냅샷(API-04). 병동을 새로 만들어 배치·EMR 명단·태그·위치·경보를 넣고 한 번에 받아 본다. */
class WardSnapshotApiTest extends AbstractIntegrationTest {

  /** %s 는 configVersion */
  private static final String LAYOUT =
      """
      {
        "configVersion": "%s",
        "bounds": [0.0, 0.0, 10.0, 6.0],
        "zones": [
          {"id": "room-1", "kind": "room", "label": "301호", "roomName": "301호",
           "polygon": [[0, 2], [5, 2], [5, 6], [0, 6]]},
          {"id": "hall", "kind": "corridor", "label": "복도", "polygon": [[0, 0], [10, 0], [10, 2], [0, 2]]}
        ],
        "mapTransform": {"tx": 1.0, "ty": 2.0, "rotDeg": 90},
        "anchorsMeasured": {"A": [0, 0]},
        "beds": [{"id": "bed-1", "zoneId": "room-1", "label": "1번 침상", "bedNo": 1, "x": 1.0, "y": 5.0}],
        "doors": [{"id": "door-1", "zoneId": "hall", "a": [10, 0], "b": [10, 2]}],
        "settings": {"bedRadiusM": 1.2, "approachRadiusM": 2.5}
      }
      """;

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private LivePositions livePositions;
  @Autowired private AlertService alertService;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String ward;
  private String tag;
  private String pa;
  private String pb;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    ward = "test-" + UUID.randomUUID().toString().substring(0, 8);
    tag = "tag-" + UUID.randomUUID().toString().substring(0, 8);
    pa = "P-" + UUID.randomUUID().toString().substring(0, 8);
    pb = "P-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, '스냅샷 병동')", ward);
  }

  @AfterEach
  void tearDown() {
    livePositions.compute(tag, before -> null);
  }

  @Test
  void snapshotCombinesLayoutPeopleDevicesPositionsAndAlerts() throws Exception {
    String version = "lab-test-" + UUID.randomUUID().toString().substring(0, 8);
    mockMvc
        .perform(
            put("/api/wards/" + ward + "/layout")
                .header("Authorization", token("HEAD_NURSE", ward))
                .contentType(MediaType.APPLICATION_JSON)
                .content(LAYOUT.formatted(version)))
        .andExpect(status().isOk());
    given(emrPatientClient.listAdmitted(ward))
        .willReturn(List.of(patient(pa, "301호", 2, true), patient(pb, "302호", 1, false)));
    given(emrStaffClient.listByWard(ward))
        .willReturn(
            List.of(
                new EmrStaff("N-1", "간호사 A", "NURSE", ward),
                new EmrStaff("N-2", "수간호사", "HEAD_NURSE", ward),
                new EmrStaff("A-1", "원무과", "ADMIN", ward)));
    mockMvc
        .perform(
            post("/api/devices")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"deviceId\": \"%s\", \"kind\": \"patient_tag\", \"wardId\": \"%s\"}"
                        .formatted(tag, ward)))
        .andExpect(status().isCreated());
    patientLinkService.link(tag, pa);
    Instant now = Instant.now();
    livePositions.compute(
        tag,
        before ->
            new LivePositions.Tracked(
                new PositionUpdated(
                    tag,
                    TargetKind.PATIENT_TAG,
                    pa,
                    1.0,
                    3.0,
                    "room-1",
                    PositionState.VALID,
                    now,
                    false),
                now,
                now,
                ward));
    UUID open = alert(pa, now.minusSeconds(30));
    UUID confirmed = alert(pb, now.minusSeconds(20));
    alertService.confirm(confirmed, ConfirmResult.FALL, "N-1");
    UUID closed = alert(pa, now.minusSeconds(10));
    alertService.confirm(closed, ConfirmResult.NOT_FALL, "N-1");
    // 종료는 후처리 초안 확정이 한다. 여기서는 결과만 만든다
    jdbcTemplate.update(
        "UPDATE alert SET status = 'CLOSED', closed_at = now() WHERE id = ?", closed);
    long seqBefore = realtimePublisher.currentSeq(ward);

    mockMvc
        .perform(snapshot(ward))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.wardId").value(ward))
        .andExpect(jsonPath("$.wardName").value("스냅샷 병동"))
        .andExpect(jsonPath("$.seq", greaterThanOrEqualTo((int) seqBefore)))
        // 배치: 웹 WardLayout 모양. 반경은 설정값, 등록 전용 값은 빠짐
        .andExpect(jsonPath("$.layout.configVersion").value(version))
        .andExpect(jsonPath("$.layout.zones[*].id", contains("room-1", "hall")))
        .andExpect(jsonPath("$.layout.beds[0].radiusM").value(1.2))
        .andExpect(jsonPath("$.layout.doors[0].approachRadiusM").value(2.5))
        .andExpect(jsonPath("$.layout.mapTransform").doesNotExist())
        .andExpect(jsonPath("$.layout.anchorsMeasured").doesNotExist())
        .andExpect(jsonPath("$.layout.settings").doesNotExist())
        // 간호사: NURSE·HEAD_NURSE 만
        .andExpect(jsonPath("$.nurses[*].id", contains("N-1", "N-2")))
        .andExpect(jsonPath("$.nurses[0].name").value("간호사 A"))
        // 환자: EMR 순서, 병실 구역·침상 표시·태그
        .andExpect(jsonPath("$.patients[*].emrPatientId", contains(pa, pb)))
        .andExpect(jsonPath("$.patients[0].zoneId").value("room-1"))
        .andExpect(jsonPath("$.patients[0].roomLabel").value("301호"))
        .andExpect(jsonPath("$.patients[0].bedLabel").value("2번 침상"))
        .andExpect(jsonPath("$.patients[0].fallHighRisk").value(true))
        .andExpect(jsonPath("$.patients[0].tagId").value(tag))
        .andExpect(jsonPath("$.patients[1].zoneId").doesNotExist())
        .andExpect(jsonPath("$.patients[1].tagId").doesNotExist())
        .andExpect(jsonPath("$.emrStale").value(false))
        .andExpect(jsonPath("$.emrFetchedAt").exists())
        // 위치·장치
        .andExpect(jsonPath("$.positions[*].targetId", contains(tag)))
        .andExpect(jsonPath("$.positions[0].targetKind").value("patient_tag"))
        .andExpect(jsonPath("$.positions[0].state").value("valid"))
        .andExpect(jsonPath("$.devices[*].deviceId", contains(tag)))
        // 경보: 끝나지 않은 것만 최신순
        .andExpect(jsonPath("$.openEvents[*].id", contains(confirmed.toString(), open.toString())))
        .andExpect(jsonPath("$.openEvents[*].id", not(hasItem(closed.toString()))))
        .andExpect(jsonPath("$.openEvents[0].status").value("confirmed"))
        .andExpect(jsonPath("$.openEvents[1].kind").value("fall"))
        .andExpect(jsonPath("$.lastVisits", empty()))
        .andExpect(jsonPath("$.monitoring").isArray())
        .andExpect(jsonPath("$.patterns", empty()));
  }

  @Test
  void snapshotStillAnswersWhenEmrIsDownAndLayoutIsMissing() throws Exception {
    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());
    given(emrStaffClient.listByWard(ward)).willThrow(new EmrUnavailableException());

    mockMvc
        .perform(snapshot(ward))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.layout").doesNotExist())
        .andExpect(jsonPath("$.nurses", hasSize(0)))
        .andExpect(jsonPath("$.patients", hasSize(0)))
        .andExpect(jsonPath("$.emrStale").value(true))
        .andExpect(jsonPath("$.emrFetchedAt").doesNotExist())
        .andExpect(jsonPath("$.openEvents", hasSize(0)));
  }

  @Test
  void seededWard3SnapshotCarriesCommonFloorPlan() throws Exception {
    mockMvc
        .perform(snapshot("ward-3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.layout.configVersion").value("lab-2026-11-09-v4"))
        .andExpect(jsonPath("$.layout.plan.walls", hasSize(17)))
        .andExpect(jsonPath("$.layout.signalAnchors[0].aliases", contains("c33-02")));
  }

  @Test
  void unknownWardIsNotFound() throws Exception {
    mockMvc
        .perform(snapshot("ward-9"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  /** 미처리 목록·실시간 연결과 같은 규칙: 토큰 없으면 401, 토큰 병동 밖은 403. 역할은 보지 않는다 */
  @Test
  void onlyStaffOfTheWardCanReadSnapshot() throws Exception {
    mockMvc
        .perform(get("/api/wards/" + ward + "/snapshot"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(
            get("/api/wards/" + ward + "/snapshot")
                .header("Authorization", token("NURSE", "ward-2")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc
        .perform(
            get("/api/wards/" + ward + "/snapshot")
                .header("Authorization", token("HEAD_NURSE", ward)))
        .andExpect(status().isOk());
  }

  /** 그 병동 간호사로 스냅샷을 부른다 */
  private MockHttpServletRequestBuilder snapshot(String wardCode) {
    return get("/api/wards/" + wardCode + "/snapshot")
        .header("Authorization", token("NURSE", wardCode));
  }

  private String token(String role, String wardCode) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef("N-001", "간호사", role, wardCode, Shift.DAY), Instant.now())
            .value();
  }

  private UUID alert(String patientId, Instant occurredAt) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                "snapshot-" + UUID.randomUUID(),
                AlertType.FALL,
                Source.AUTO,
                tag,
                patientId,
                ward,
                "301호",
                2,
                true,
                "radar-snapshot",
                occurredAt,
                Map.of("score", 0.9)))
        .alertId();
  }

  private EmrPatient patient(String id, String room, int bed, boolean fallHighRisk) {
    return new EmrPatient(
        id,
        ward,
        "환자 " + id,
        LocalDate.of(1940, 1, 1),
        "F",
        room,
        bed,
        fallHighRisk,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
