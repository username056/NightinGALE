package com.ssafy.nightingale.ward;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractProductionSecurityTest;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 운영과 같은 permit-all=false 사용자 체인에서 병동 배치 쓰기 규칙(자기 병동 HEAD_NURSE, S15P31C101-272) */
class LayoutProductionSecurityTest extends AbstractProductionSecurityTest {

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
            put("/api/wards/ward-3/layout").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsNurseBeforeReadingTheBody() throws Exception {
    mockMvc
        .perform(
            put("/api/wards/ward-3/layout")
                .header("Authorization", token("NURSE", "ward-3"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc
        .perform(
            patch("/api/wards/ward-3/layout/settings")
                .header("Authorization", token("NURSE", "ward-3"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainRejectsHeadNurseOfAnotherWard() throws Exception {
    mockMvc
        .perform(
            patch("/api/wards/ward-3/layout/settings")
                .header("Authorization", token("HEAD_NURSE", "ward-2"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bedRadiusM\": 1.0}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  private String token(String role, String ward) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef("H-SEC", "보안 테스트", role, ward, Shift.DAY), Instant.now())
            .value();
  }
}
