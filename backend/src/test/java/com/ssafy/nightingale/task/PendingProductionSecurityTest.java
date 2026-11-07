package com.ssafy.nightingale.task;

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
import com.ssafy.nightingale.task.dto.PendingListResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 운영과 같은 permit-all=false 사용자 체인에서 미처리 목록·구술 환자 선택 권한(S15P31C101-593) */
class PendingProductionSecurityTest extends AbstractProductionSecurityTest {

  private static final String PATH = "/api/wards/ward-3/pending";

  @Autowired private WebApplicationContext context;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void productionChainRejectsPendingWithoutToken() throws Exception {
    mockMvc
        .perform(get(PATH))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsPendingFromHeadNurse() throws Exception {
    mockMvc
        .perform(get(PATH).header("Authorization", "Bearer " + token("HEAD_NURSE", "ward-3")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainRejectsAnotherWardsPending() throws Exception {
    mockMvc
        .perform(get(PATH).header("Authorization", "Bearer " + token("NURSE", "ward-2")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseOfTheWardReachTheController() throws Exception {
    given(pendingService.find("ward-3")).willReturn(new PendingListResponse(List.of()));

    mockMvc
        .perform(get(PATH).header("Authorization", "Bearer " + token("NURSE", "ward-3")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void productionChainRejectsResolveWithoutToken() throws Exception {
    mockMvc
        .perform(resolveRequest(UUID.randomUUID()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsResolveFromHeadNurse() throws Exception {
    mockMvc
        .perform(
            resolveRequest(UUID.randomUUID())
                .header("Authorization", "Bearer " + token("HEAD_NURSE", "ward-3")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseResolveADictation() throws Exception {
    UUID captureId = UUID.randomUUID();

    mockMvc
        .perform(
            resolveRequest(captureId).header("Authorization", "Bearer " + token("NURSE", "ward-3")))
        .andExpect(status().isAccepted());

    verify(draftService).resolveDictation(captureId, "P-0001");
  }

  private static MockHttpServletRequestBuilder resolveRequest(UUID captureId) {
    return post("/api/dictations/" + captureId + "/resolve")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"emrPatientId\":\"P-0001\"}");
  }

  private String token(String role, String wardId) {
    return tokenService
        .issue(new NurseRef("T593-SECURITY", "테스트 간호사", role, wardId, Shift.DAY), Instant.now())
        .value();
  }
}
