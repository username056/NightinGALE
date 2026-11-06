package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S15P31C101-596: 경보 현장 확인(ALM-04) 저장
 *
 * <ul>
 *   <li>OPEN → CONFIRMED 와 결과·확인자·시각 저장
 *   <li>같은 결과 재확인·동시 확인은 처음 기록 유지, 다른 결과는 하나만 성공
 *   <li>커밋 후에만 safety.event.updated
 *   <li>permit-all 체인 역할 검사. 운영 체인은 {@link AlertProductionSecurityTest}
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AlertConfirmApiTest {

  private static final String EVENT_PREFIX = "T596-";
  private static final String WARD = "ward-3";

  @Autowired private WebApplicationContext context;
  @Autowired private AlertService alertService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private ObjectMapper objectMapper;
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
  void openAlertIsConfirmedWithResultNurseAndTimeThenAnnounced() throws Exception {
    UUID alertId = openAlert();
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-A", "FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.alertId").value(alertId.toString()))
        .andExpect(jsonPath("$.status").value("CONFIRMED"))
        .andExpect(jsonPath("$.result").value("FALL"))
        .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
        .andExpect(jsonPath("$.confirmedAt").exists())
        .andExpect(jsonPath("$.draftId").doesNotExist());

    Map<String, Object> row = row(alertId);
    assertThat(row)
        .containsEntry("status", "CONFIRMED")
        .containsEntry("result", "FALL")
        .containsEntry("confirmed_by", "N-596-A")
        .containsEntry("version", 1);
    assertThat(row.get("confirmed_at")).isNotNull();

    ArgumentCaptor<SafetyEventPayload> payload = ArgumentCaptor.forClass(SafetyEventPayload.class);
    verify(realtimePublisher)
        .broadcast(eq(WARD), eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED), payload.capture());
    assertThat(payload.getValue().id()).isEqualTo(alertId);
    assertThat(payload.getValue().status()).isEqualTo("confirmed");
    assertThat(payload.getValue().result()).isEqualTo(ConfirmResult.FALL);
  }

  @Test
  void sameResultAgainKeepsTheFirstRecordAndDoesNotAnnounceTwice() throws Exception {
    UUID alertId = openAlert();
    JsonNode first = body(confirm(alertId, "N-596-A", "NOT_FALL").andReturn());
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-B", "NOT_FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
        .andExpect(jsonPath("$.confirmedAt").value(first.get("confirmedAt").asString()));

    assertThat(row(alertId)).containsEntry("confirmed_by", "N-596-A").containsEntry("version", 1);
    verify(realtimePublisher, never()).broadcast(any(), any(), any());
  }

  @Test
  void differentResultAfterConfirmationIsRejectedAndKeepsTheFirstResult() throws Exception {
    UUID alertId = openAlert();
    confirm(alertId, "N-596-A", "FALL").andExpect(status().isOk());
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-B", "NOT_FALL")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ALERT_NOT_OPEN"));

    assertThat(row(alertId))
        .containsEntry("result", "FALL")
        .containsEntry("confirmed_by", "N-596-A");
    verify(realtimePublisher, never()).broadcast(any(), any(), any());
  }

  @Test
  void closedAlertCannotBeConfirmed() throws Exception {
    UUID alertId = openAlert();
    jdbcTemplate.update(
        "UPDATE alert SET status = 'CLOSED', closed_at = now() WHERE id = ?", alertId);

    confirm(alertId, "N-596-A", "FALL")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ALERT_NOT_OPEN"));

    assertThat(row(alertId)).containsEntry("status", "CLOSED");
    assertThat(row(alertId).get("result")).isNull();
  }

  @Test
  void unknownAlertIs404() throws Exception {
    confirm(UUID.randomUUID(), "N-596-A", "FALL")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("ALERT_NOT_FOUND"));
  }

  /** 회귀: 경로 UUID 변환 실패가 전역 처리기의 500 으로 떨어지지 않음 */
  @Test
  void malformedAlertIdIs400NotServerError() throws Exception {
    mockMvc
        .perform(
            post("/api/alerts/not-a-uuid/confirm")
                .header("Authorization", bearer("N-596-A", "NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"FALL\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  /** 장애 주입: 커밋 후 알림용 병동 조회가 실패해도 확인 결과는 200, 저장은 유지 */
  @Test
  void wardLookupFailureAfterCommitStillReturnsTheConfirmation() throws Exception {
    UUID alertId = openAlert();
    clearInvocations(realtimePublisher);
    willThrow(new IllegalStateException("ward lookup down")).given(wardService).codeOf(any());

    confirm(alertId, "N-596-A", "FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED"));

    assertThat(row(alertId)).containsEntry("status", "CONFIRMED");
    verify(realtimePublisher, never()).broadcast(any(), any(), any());
  }

  @Test
  void unknownResultValueIs400() throws Exception {
    mockMvc
        .perform(
            post("/api/alerts/" + openAlert() + "/confirm")
                .header("Authorization", bearer("N-596-A", "NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"MAYBE\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  /** 같은 결과 동시 확인: 둘 다 200, 둘 다 먼저 커밋한 간호사·시각 */
  @Test
  void concurrentSameResultConfirmationsKeepTheFirstNurseAndTime() throws Exception {
    UUID alertId = openAlert();
    clearInvocations(realtimePublisher);

    List<MvcResult> results =
        runTogether(
            List.of(
                () -> confirm(alertId, "N-596-A", "FALL").andReturn(),
                () -> confirm(alertId, "N-596-B", "FALL").andReturn()));

    assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));
    Map<String, Object> row = row(alertId);
    String winner = (String) row.get("confirmed_by");
    for (MvcResult result : results) {
      JsonNode body = body(result);
      assertThat(body.get("confirmedBy").asString()).isEqualTo(winner);
      assertThat(Instant.parse(body.get("confirmedAt").asString()))
          .isEqualTo(((java.sql.Timestamp) row.get("confirmed_at")).toInstant());
    }
    assertThat(row).containsEntry("version", 1);
    verify(realtimePublisher, times(1))
        .broadcast(eq(WARD), eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED), any());
  }

  /** 다른 결과 동시 확인: 하나만 200, 저장된 결과는 이긴 쪽 */
  @Test
  void concurrentDifferentResultsLetOnlyOneWin() throws Exception {
    UUID alertId = openAlert();

    List<MvcResult> results =
        runTogether(
            List.of(
                () -> confirm(alertId, "N-596-A", "FALL").andReturn(),
                () -> confirm(alertId, "N-596-B", "NOT_FALL").andReturn()));

    List<MvcResult> ok = results.stream().filter(r -> r.getResponse().getStatus() == 200).toList();
    List<MvcResult> conflict =
        results.stream().filter(r -> r.getResponse().getStatus() == 409).toList();
    assertThat(ok).hasSize(1);
    assertThat(conflict).hasSize(1);
    assertThat(row(alertId).get("result")).isEqualTo(body(ok.get(0)).get("result").asString());
  }

  @Test
  void headNurseIsForbidden() throws Exception {
    UUID alertId = openAlert();

    mockMvc
        .perform(
            post("/api/alerts/" + alertId + "/confirm")
                .header("Authorization", bearer("H-596", "HEAD_NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"FALL\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));

    assertThat(row(alertId)).containsEntry("status", "OPEN");
  }

  @Test
  void openApiDescribesTheConfirmResponseWithoutDraftId() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.paths['/api/alerts/{alertId}/confirm'].post.responses['409']").exists())
        .andExpect(
            jsonPath("$.components.schemas.AlertConfirmResponse.properties.draftId").doesNotExist())
        .andExpect(
            jsonPath("$.components.schemas.AlertConfirmResponse.properties.result").exists());
  }

  // ---- 도우미 ----

  private UUID openAlert() {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                AlertType.FALL,
                Source.AUTO,
                "patient-tag-01",
                "P-0007",
                WARD,
                "305호",
                2,
                true,
                "radar-305",
                Instant.parse("2026-11-06T00:10:00Z"),
                Map.of()))
        .alertId();
  }

  private org.springframework.test.web.servlet.ResultActions confirm(
      UUID alertId, String staffId, String result) throws Exception {
    return mockMvc.perform(
        post("/api/alerts/" + alertId + "/confirm")
            .header("Authorization", bearer(staffId, "NURSE"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"result\":\"" + result + "\"}"));
  }

  private Map<String, Object> row(UUID alertId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, result, confirmed_by, confirmed_at, version FROM alert WHERE id = ?",
        alertId);
  }

  private JsonNode body(MvcResult result) throws Exception {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private String bearer(String staffId, String role) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef(staffId, "테스트 간호사", role, WARD, Shift.DAY), Instant.now())
            .value();
  }

  private static <T> List<T> runTogether(List<Callable<T>> calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> call : calls) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(10, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }
}
