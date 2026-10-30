package com.ssafy.nightingale.nurse.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

/** 운영과 같은 보안(permit-all=false)에서 로그인(API-01)과 내 정보(API-02). Mock EMR 은 가짜로 바꾼다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "nightingale.security.permit-all=false")
@ActiveProfiles("test")
class AuthControllerTest {

  private static final EmrStaff NURSE_A = new EmrStaff("N-001", "간호사 A", "NURSE", "ward-3");

  @Autowired private WebApplicationContext context;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TokenService tokenService;
  @Autowired private JwtEncoder jwtEncoder;
  @MockitoBean private EmrStaffClient emrStaffClient;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void loginIssuesTokenAndMeReadsIt() throws Exception {
    given(emrStaffClient.verify("nurse01", "demo1234")).willReturn(Optional.of(NURSE_A));

    String body =
        mockMvc
            .perform(
                login("{\"loginId\":\"nurse01\",\"password\":\"demo1234\",\"shift\":\"NIGHT\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.expiresAt").isString())
            .andExpect(jsonPath("$.nurse.staffId").value("N-001"))
            .andExpect(jsonPath("$.nurse.shift").value("NIGHT"))
            .andExpect(jsonPath("$.nurse.phoneDeviceId").value("nurse1"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String token = objectMapper.readTree(body).get("accessToken").asString();

    mockMvc
        .perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.staffId").value("N-001"))
        .andExpect(jsonPath("$.name").value("간호사 A"))
        .andExpect(jsonPath("$.role").value("NURSE"))
        .andExpect(jsonPath("$.wardId").value("ward-3"))
        .andExpect(jsonPath("$.shift").value("NIGHT"))
        .andExpect(jsonPath("$.phoneDeviceId").value("nurse1"));
  }

  @Test
  void loginWithoutShiftDecidesItFromClock() throws Exception {
    given(emrStaffClient.verify("nurse01", "demo1234")).willReturn(Optional.of(NURSE_A));

    mockMvc
        .perform(login("{\"loginId\":\"nurse01\",\"password\":\"demo1234\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nurse.shift").isString());
  }

  @Test
  void wrongPasswordIsLoginFailed() throws Exception {
    given(emrStaffClient.verify(anyString(), anyString())).willReturn(Optional.empty());

    mockMvc
        .perform(login("{\"loginId\":\"nurse01\",\"password\":\"wrong\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("NURSE_LOGIN_FAILED"));
  }

  @Test
  void emrDownIsServiceUnavailable() throws Exception {
    given(emrStaffClient.verify(anyString(), anyString()))
        .willThrow(new BusinessException(ErrorCode.EMR_UNAVAILABLE));

    mockMvc
        .perform(login("{\"loginId\":\"nurse01\",\"password\":\"demo1234\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  @Test
  void blankLoginIdIsValidationFailed() throws Exception {
    mockMvc
        .perform(login("{\"loginId\":\"\",\"password\":\"demo1234\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.detail").value("loginId 를 입력하세요."));
  }

  @Test
  void unknownShiftIsValidationFailed() throws Exception {
    mockMvc
        .perform(login("{\"loginId\":\"nurse01\",\"password\":\"demo1234\",\"shift\":\"EVENING\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void meWithoutTokenIsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/auth/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void meWithBrokenTokenIsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/auth/me").header("Authorization", "Bearer not-a-token"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  /** 프런트가 만료된 토큰을 공통으로 붙여 보내도 다시 로그인할 수 있어야 한다. */
  @Test
  void loginIgnoresExpiredTokenHeader() throws Exception {
    given(emrStaffClient.verify("nurse01", "demo1234")).willReturn(Optional.of(NURSE_A));
    String expired =
        tokenService
            .issue(
                new NurseRef("N-001", "간호사 A", "NURSE", "ward-3", Shift.DAY),
                Instant.now().minus(Duration.ofDays(1)))
            .value();

    mockMvc
        .perform(get("/api/auth/me").header("Authorization", "Bearer " + expired))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            post("/api/auth/login")
                .header("Authorization", "Bearer " + expired)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"nurse01\",\"password\":\"demo1234\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nurse.staffId").value("N-001"));
  }

  /** 서명은 맞아도 NurseRef 로 바꿀 값이 빠졌으면 500 이 아니라 401. */
  @Test
  void tokenWithoutShiftIsUnauthorized() throws Exception {
    String token =
        sign(claims().claim("name", "간호사 A").claim("role", "NURSE").claim("wardId", "ward-3"));

    mockMvc
        .perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void tokenFromAnotherIssuerIsUnauthorized() throws Exception {
    String token =
        sign(
            claims()
                .issuer("someone-else")
                .claim("name", "간호사 A")
                .claim("role", "NURSE")
                .claim("wardId", "ward-3")
                .claim("shift", "DAY"));

    mockMvc
        .perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized());
  }

  /** 발급자·subject·시각만 채운 claim. 나머지는 테스트마다 넣는다. */
  private static JwtClaimsSet.Builder claims() {
    Instant now = Instant.now();
    return JwtClaimsSet.builder()
        .issuer(TokenService.ISSUER)
        .subject("N-001")
        .issuedAt(now)
        .expiresAt(now.plus(Duration.ofHours(1)));
  }

  private String sign(JwtClaimsSet.Builder claims) {
    return jwtEncoder
        .encode(
            JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
        .getTokenValue();
  }

  private static org.springframework.test.web.servlet.RequestBuilder login(String json) {
    return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json);
  }
}
