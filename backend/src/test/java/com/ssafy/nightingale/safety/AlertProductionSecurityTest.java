package com.ssafy.nightingale.safety;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractProductionSecurityTest;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import com.ssafy.nightingale.safety.dto.AlertPageResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 운영과 같은 permit-all=false 사용자 체인에서 ALM-04 역할 규칙(S15P31C101-596) */
class AlertProductionSecurityTest extends AbstractProductionSecurityTest {

  private static final String STAFF_ID = "T596-SECURITY";

  @Autowired private WebApplicationContext context;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void productionChainRejectsMissingTokenBeforeReadingTheBody() throws Exception {
    mockMvc
        .perform(
            post("/api/alerts/" + UUID.randomUUID() + "/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsHeadNurseBeforeReadingTheBody() throws Exception {
    mockMvc
        .perform(
            post("/api/alerts/" + UUID.randomUUID() + "/confirm")
                .header("Authorization", "Bearer " + token("HEAD_NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseReachTheController() throws Exception {
    UUID alertId = UUID.randomUUID();
    given(alertService.confirm(alertId, ConfirmResult.FALL, STAFF_ID))
        .willReturn(
            new ConfirmedAlert(
                alertId,
                AlertStatus.CONFIRMED,
                ConfirmResult.FALL,
                Instant.now(),
                STAFF_ID,
                null,
                null));

    mockMvc
        .perform(
            post("/api/alerts/" + alertId + "/confirm")
                .header("Authorization", "Bearer " + token("NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"FALL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedBy").value(STAFF_ID));

    verify(alertService).confirm(eq(alertId), eq(ConfirmResult.FALL), eq(STAFF_ID));
  }

  @Test
  void productionChainProtectsAlertListWithNurseRole() throws Exception {
    mockMvc
        .perform(get("/api/alerts"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(get("/api/alerts").header("Authorization", "Bearer " + token("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));

    given(alertQueryService.find("ward-3", null, 0, 50))
        .willReturn(new AlertPageResponse(List.of(), 0, 50, 0, 0));
    mockMvc
        .perform(get("/api/alerts").header("Authorization", "Bearer " + token("NURSE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    verify(alertQueryService).find("ward-3", null, 0, 50);
  }

  private String token(String role) {
    return tokenService
        .issue(new NurseRef(STAFF_ID, "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }
}
