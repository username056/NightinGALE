package com.ssafy.nightingale.charting;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractProductionSecurityTest;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 운영과 같은 permit-all=false 에서 환자 EMR 간호기록 목록은 로그인해야 본다(환자 조회 API-07 과 같은 규칙) */
class EmrNursingRecordProductionSecurityTest extends AbstractProductionSecurityTest {

  private static final String PATH = "/api/patients/P-0003/nursing-records";

  @Autowired private WebApplicationContext context;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void productionChainRejectsRecordsWithoutToken() throws Exception {
    mockMvc
        .perform(get(PATH))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainLetsALoggedInNurseReachTheController() throws Exception {
    given(emrNursingRecordQueryService.list("P-0003")).willReturn(List.of());

    mockMvc
        .perform(get(PATH).header("Authorization", "Bearer " + token("NURSE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  private String token(String role) {
    return tokenService
        .issue(new NurseRef("T-EMR-RECORDS", "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }
}
