package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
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

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.safety.dto.SafetyEventPayload;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
 *   <li>FALL 은 OPEN → CONFIRMED, NOT_FALL 은 UPDATE 한 번으로 OPEN → CLOSED(closedAt = confirmedAt)
 *   <li>같은 결과 재확인·동시 확인은 상태(CONFIRMED·CLOSED)와 상관없이 처음 기록 유지, 다른 결과는 하나만 성공
 *   <li>커밋 후에만 safety.event.updated
 *   <li>permit-all 체인 역할 검사. 운영 체인은 {@link AlertProductionSecurityTest}
 * </ul>
 */
class AlertConfirmApiTest extends AbstractIntegrationTest {

  private static final String EVENT_PREFIX = "T596-";
  private static final String WARD = "ward-3";

  @Autowired private WebApplicationContext context;
  @Autowired private AlertService alertService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private ObjectMapper objectMapper;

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
        .andExpect(jsonPath("$.closedAt").value(nullValue()))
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
  void notFallIsClosedByTheConfirmRequestAndAnnouncedOnce() throws Exception {
    UUID alertId = openAlert();
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-A", "NOT_FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.alertId").value(alertId.toString()))
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.result").value("NOT_FALL"))
        .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
        .andExpect(jsonPath("$.closedAt").exists());

    Map<String, Object> row = row(alertId);
    assertThat(row)
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "NOT_FALL")
        .containsEntry("confirmed_by", "N-596-A")
        .containsEntry("version", 1);
    assertThat(row.get("closed_at")).isNotNull();
    assertThat(((java.sql.Timestamp) row.get("closed_at")).toInstant())
        .isEqualTo(((java.sql.Timestamp) row.get("confirmed_at")).toInstant());

    ArgumentCaptor<SafetyEventPayload> payload = ArgumentCaptor.forClass(SafetyEventPayload.class);
    verify(realtimePublisher, times(1))
        .broadcast(eq(WARD), eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED), payload.capture());
    assertThat(payload.getValue().status()).isEqualTo("closed");
    assertThat(payload.getValue().result()).isEqualTo(ConfirmResult.NOT_FALL);
  }

  /** 위험 구역 접근(과 예전 패턴 변화) 경보는 CHECKED(확인함)로 바로 닫힌다. 기록에 낙상 결과가 남지 않는다 */
  @Test
  void nonFallAlertsAreClosedByCheckedAndAnnouncedOnce() throws Exception {
    for (AlertType type : List.of(AlertType.EXIT_APPROACH, AlertType.BEHAVIOR)) {
      UUID alertId = openAlert(type);
      clearInvocations(realtimePublisher);

      confirm(alertId, "N-596-A", "CHECKED")
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("CLOSED"))
          .andExpect(jsonPath("$.result").value("CHECKED"))
          .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
          .andExpect(jsonPath("$.closedAt").exists());

      Map<String, Object> row = row(alertId);
      assertThat(row)
          .as(type.name())
          .containsEntry("status", "CLOSED")
          .containsEntry("result", "CHECKED");
      assertThat(((java.sql.Timestamp) row.get("closed_at")).toInstant())
          .isEqualTo(((java.sql.Timestamp) row.get("confirmed_at")).toInstant());

      ArgumentCaptor<SafetyEventPayload> payload =
          ArgumentCaptor.forClass(SafetyEventPayload.class);
      verify(realtimePublisher, times(1))
          .broadcast(eq(WARD), eq(SafetyMessageTypes.SAFETY_EVENT_UPDATED), payload.capture());
      assertThat(payload.getValue().status()).isEqualTo("closed");
      assertThat(payload.getValue().result()).isEqualTo(ConfirmResult.CHECKED);

      // 같은 결과로 다시 보내면 처음 기록 그대로(재시도 안전)
      confirm(alertId, "N-596-B", "CHECKED")
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.confirmedBy").value("N-596-A"));
    }
  }

  /** 위험 구역 접근 경보에 낙상 결과를 보내면 409, 경보는 열린 채 그대로 */
  @Test
  void exitApproachRejectsFallResults() throws Exception {
    UUID alertId = openAlert(AlertType.EXIT_APPROACH);
    clearInvocations(realtimePublisher);

    for (String result : List.of("FALL", "NOT_FALL")) {
      confirm(alertId, "N-596-A", result)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("ALERT_RESULT_NOT_ALLOWED"));
    }

    assertThat(row(alertId)).containsEntry("status", "OPEN").containsEntry("result", null);
    verify(realtimePublisher, never()).broadcast(any(), safetyMessage(), any());
  }

  /** 낙상 계열 경보에 CHECKED 를 보내면 409. 이미 닫힌 낙상 경보여도 ALERT_NOT_OPEN 이 아니라 결과 오류로 알린다 */
  @Test
  void fallAlertsRejectChecked() throws Exception {
    for (AlertType type : List.of(AlertType.FALL, AlertType.FALL_SUSPECT)) {
      UUID alertId = openAlert(type);

      confirm(alertId, "N-596-A", "CHECKED")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("ALERT_RESULT_NOT_ALLOWED"));
      assertThat(row(alertId)).as(type.name()).containsEntry("status", "OPEN");

      confirm(alertId, "N-596-A", "NOT_FALL").andExpect(status().isOk());
      confirm(alertId, "N-596-A", "CHECKED")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("ALERT_RESULT_NOT_ALLOWED"));
      assertThat(row(alertId)).as(type.name()).containsEntry("result", "NOT_FALL");
    }
  }

  @Test
  void sameResultAgainKeepsTheFirstRecordAndDoesNotAnnounceTwice() throws Exception {
    UUID alertId = openAlert();
    JsonNode first = body(confirm(alertId, "N-596-A", "NOT_FALL").andReturn());
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-B", "NOT_FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
        .andExpect(jsonPath("$.confirmedAt").value(first.get("confirmedAt").asString()))
        .andExpect(jsonPath("$.closedAt").value(first.get("closedAt").asString()));

    assertThat(row(alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("confirmed_by", "N-596-A")
        .containsEntry("version", 1);
    verify(realtimePublisher, never()).broadcast(any(), safetyMessage(), any());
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
    verify(realtimePublisher, never()).broadcast(any(), safetyMessage(), any());
  }

  /** 후처리 초안 확정으로 닫힌 FALL 경보: 같은 결과 재시도는 200(현재 상태 CLOSED), 다른 결과는 409 */
  @Test
  void closedFallAlertAcceptsTheSameResultAgainButRejectsADifferentOne() throws Exception {
    UUID alertId = openAlert();
    JsonNode first = body(confirm(alertId, "N-596-A", "FALL").andReturn());
    jdbcTemplate.update(
        "UPDATE alert SET status = 'CLOSED', closed_at = now(), version = version + 1 WHERE id = ?",
        alertId);
    clearInvocations(realtimePublisher);

    confirm(alertId, "N-596-B", "FALL")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.result").value("FALL"))
        .andExpect(jsonPath("$.confirmedBy").value("N-596-A"))
        .andExpect(jsonPath("$.confirmedAt").value(first.get("confirmedAt").asString()))
        .andExpect(jsonPath("$.closedAt").exists());
    confirm(alertId, "N-596-B", "NOT_FALL")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ALERT_NOT_OPEN"));

    assertThat(row(alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "FALL")
        .containsEntry("confirmed_by", "N-596-A")
        .containsEntry("version", 2);
    verify(realtimePublisher, never()).broadcast(any(), safetyMessage(), any());
  }

  /** 결과 없이 닫힌 경보(정상 흐름에는 없음, 수동 데이터)는 어떤 결과든 409 */
  @Test
  void closedAlertWithoutResultCannotBeConfirmed() throws Exception {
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
    verify(realtimePublisher, never()).broadcast(any(), safetyMessage(), any());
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

  @Test
  void concurrentSameNotFallConfirmationsCloseAndAnnounceOnce() throws Exception {
    UUID alertId = openAlert();
    clearInvocations(realtimePublisher);

    List<MvcResult> results =
        runTogether(
            List.of(
                () -> confirm(alertId, "N-596-A", "NOT_FALL").andReturn(),
                () -> confirm(alertId, "N-596-B", "NOT_FALL").andReturn()));

    assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));
    assertThat(results)
        .allSatisfy(
            r -> {
              try {
                assertThat(body(r).get("status").asString()).isEqualTo("CLOSED");
              } catch (Exception e) {
                throw new AssertionError(e);
              }
            });
    assertThat(row(alertId))
        .containsEntry("status", "CLOSED")
        .containsEntry("result", "NOT_FALL")
        .containsEntry("version", 1);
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
        .andExpect(jsonPath("$.components.schemas.AlertConfirmResponse.properties.result").exists())
        .andExpect(
            jsonPath("$.components.schemas.AlertConfirmResponse.properties.closedAt").exists());
  }

  // ---- 도우미 ----

  private UUID openAlert() {
    return openAlert(AlertType.FALL);
  }

  private UUID openAlert(AlertType type) {
    return alertService
        .createAlert(
            new AlertCreateCommand(
                EVENT_PREFIX + UUID.randomUUID(),
                type,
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
        "SELECT status, result, confirmed_by, confirmed_at, closed_at, version FROM alert WHERE id = ?",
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

  /** 경보 메시지(safety.*)만 센다. 같은 컨텍스트의 장치 상태 감시가 보내는 device.status 는 세지 않는다 */
  private static String safetyMessage() {
    return startsWith("safety.");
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
