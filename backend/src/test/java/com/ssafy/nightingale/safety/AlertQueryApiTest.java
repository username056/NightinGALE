package com.ssafy.nightingale.safety;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 병동 전체·환자별 경보 목록의 범위, 정렬, 페이징, 권한 계약. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AlertQueryApiTest {

  private static final String EVENT_PREFIX = "T-ALERT-QUERY-";
  private static final String STAFF_ID = "T-ALERT-QUERY-NURSE";
  private static final Instant BASE = Instant.parse("2026-11-06T00:00:00Z");

  @Autowired private WebApplicationContext context;
  @Autowired private AlertService alertService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;
  @MockitoSpyBean private WardService wardService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update("DELETE FROM alert WHERE event_id LIKE ?", EVENT_PREFIX + "%");
  }

  @Test
  void listsOnlyTheNursesWardNewestFirstWithStablePageMetadata() throws Exception {
    UUID oldest = alert("ward-3", "P-A", BASE.plusSeconds(1));
    UUID confirmed = alert("ward-3", "P-B", BASE.plusSeconds(2));
    alertService.confirm(confirmed, ConfirmResult.FALL, STAFF_ID);
    UUID closed = alert("ward-3", "P-A", BASE.plusSeconds(3));
    alertService.confirm(closed, ConfirmResult.NOT_FALL, STAFF_ID);
    jdbcTemplate.update(
        "UPDATE alert SET status='CLOSED', closed_at=now(), version=version+1 WHERE id=?", closed);
    alert("ward-2", "P-A", BASE.plusSeconds(4));

    mockMvc
        .perform(
            get("/api/alerts")
                .header("Authorization", bearer(token("NURSE", "ward-3")))
                .param("page", "0")
                .param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].alertId").value(closed.toString()))
        .andExpect(jsonPath("$.items[0].status").value("CLOSED"))
        .andExpect(jsonPath("$.items[0].result").value("NOT_FALL"))
        .andExpect(jsonPath("$.items[1].alertId").value(confirmed.toString()))
        .andExpect(jsonPath("$.items[1].status").value("CONFIRMED"))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));

    mockMvc
        .perform(
            get("/api/alerts")
                .header("Authorization", bearer(token("NURSE", "ward-3")))
                .param("page", "1")
                .param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].alertId").value(oldest.toString()));
  }

  @Test
  void filtersByPatientInsideTheSameWard() throws Exception {
    UUID first = alert("ward-3", "P-A", BASE.plusSeconds(1));
    alert("ward-3", "P-B", BASE.plusSeconds(2));
    UUID latest = alert("ward-3", "P-A", BASE.plusSeconds(3));
    alert("ward-2", "P-A", BASE.plusSeconds(4));

    mockMvc
        .perform(
            get("/api/alerts")
                .header("Authorization", bearer(token("NURSE", "ward-3")))
                .param("emrPatientId", "P-A"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].alertId").value(latest.toString()))
        .andExpect(jsonPath("$.items[1].alertId").value(first.toString()))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  void rejectsInvalidQueryAndUnknownWard() throws Exception {
    String nurse = bearer(token("NURSE", "ward-3"));
    mockMvc
        .perform(get("/api/alerts").header("Authorization", nurse).param("size", "101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    mockMvc
        .perform(get("/api/alerts").header("Authorization", nurse).param("emrPatientId", " "))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    mockMvc
        .perform(get("/api/alerts").header("Authorization", bearer(token("NURSE", "ward-unknown"))))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  @Test
  void permitAllChainStillRequiresNurseRole() throws Exception {
    mockMvc.perform(get("/api/alerts")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/alerts").header("Authorization", bearer(token("HEAD_NURSE", "ward-3"))))
        .andExpect(status().isForbidden());
  }

  private UUID alert(String wardCode, String patientId, Instant occurredAt) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                AlertType.FALL,
                Source.AUTO,
                "tag-" + patientId,
                patientId,
                wardCode,
                "305호",
                2,
                true,
                "radar-query",
                occurredAt,
                Map.of("score", 0.9)))
        .alertId();
  }

  private String token(String role, String wardCode) {
    return tokenService
        .issue(new NurseRef(STAFF_ID, "조회 간호사", role, wardCode, Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }
}
