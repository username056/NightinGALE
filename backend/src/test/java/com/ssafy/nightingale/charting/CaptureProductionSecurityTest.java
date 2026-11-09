package com.ssafy.nightingale.charting;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractProductionSecurityTest;
import com.ssafy.nightingale.charting.dto.CaptureDraftResponse;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 운영과 같은 permit-all=false 사용자 체인에서 CHT-01 역할 규칙을 확인한다. */
class CaptureProductionSecurityTest extends AbstractProductionSecurityTest {

  private static final String FIXTURE = "fixtures/capture-create-request.json";
  private static final String STAFF_ID = "T333-SECURITY";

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
        .perform(post("/api/captures").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsHeadNurseBeforeReadingTheBody() throws Exception {
    mockMvc
        .perform(
            post("/api/captures")
                .header("Authorization", "Bearer " + token("HEAD_NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseReachTheController() throws Exception {
    UUID captureId = UUID.randomUUID();
    given(captureService.accept(eq(STAFF_ID), any(), any())).willReturn(captureId);

    mockMvc
        .perform(
            post("/api/captures")
                .header("Authorization", "Bearer " + token("NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(fixture()))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.captureId").value(captureId.toString()));

    verify(captureService).accept(eq(STAFF_ID), any(), any());
  }

  @Test
  void productionChainRejectsDraftWithoutToken() throws Exception {
    mockMvc
        .perform(get("/api/drafts/" + UUID.randomUUID()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsDraftFromHeadNurse() throws Exception {
    mockMvc
        .perform(
            get("/api/drafts/" + UUID.randomUUID())
                .header("Authorization", "Bearer " + token("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseReachTheDraftController() throws Exception {
    UUID draftId = UUID.randomUUID();

    mockMvc
        .perform(get("/api/drafts/" + draftId).header("Authorization", "Bearer " + token("NURSE")))
        .andExpect(status().isOk());

    verify(draftService).review(draftId);
  }

  /** S15P31C101-595: 접수로 초안 찾기·환자별 목록도 NURSE 만 */
  @Test
  void productionChainRejectsDraftLookupsWithoutToken() throws Exception {
    mockMvc
        .perform(get("/api/captures/" + UUID.randomUUID() + "/draft"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(get("/api/drafts").param("emrPatientId", "P-0001"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsDraftLookupsFromHeadNurse() throws Exception {
    mockMvc
        .perform(
            get("/api/captures/" + UUID.randomUUID() + "/draft")
                .header("Authorization", "Bearer " + token("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc
        .perform(
            get("/api/drafts")
                .param("emrPatientId", "P-0001")
                .header("Authorization", "Bearer " + token("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void productionChainLetsANurseReachTheDraftLookups() throws Exception {
    UUID captureId = UUID.randomUUID();
    given(draftQueryService.findByCapture(captureId))
        .willReturn(new CaptureDraftResponse(captureId, null));

    mockMvc
        .perform(
            get("/api/captures/" + captureId + "/draft")
                .header("Authorization", "Bearer " + token("NURSE")))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get("/api/drafts")
                .param("emrPatientId", "P-0001")
                .param("date", "2026-11-05")
                .header("Authorization", "Bearer " + token("NURSE")))
        .andExpect(status().isOk());

    verify(draftQueryService).findByCapture(captureId);
    verify(draftQueryService).findByPatient("P-0001", LocalDate.of(2026, 11, 5));
  }

  /** 음성 업로드(S15P31C101-541)도 같은 규칙. 이 컨텍스트는 저장소를 꺼 컨트롤러가 없어도 보안 필터가 먼저 판정 */
  @Test
  void productionChainRejectsAudioUploadWithoutToken() throws Exception {
    mockMvc
        .perform(post("/api/audio-assets").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsAudioUploadFromHeadNurse() throws Exception {
    mockMvc
        .perform(
            post("/api/audio-assets/" + UUID.randomUUID() + "/complete")
                .header("Authorization", "Bearer " + token("HEAD_NURSE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  /** 재생 URL. GET 경로를 따로 걸지 않으면 운영 체인의 authenticated() 에 걸려 수간호사가 통과 */
  @Test
  void productionChainRejectsAudioPlaybackWithoutToken() throws Exception {
    mockMvc
        .perform(get("/api/audio-assets/" + UUID.randomUUID() + "/playback"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
  }

  @Test
  void productionChainRejectsAudioPlaybackFromHeadNurse() throws Exception {
    mockMvc
        .perform(
            get("/api/audio-assets/" + UUID.randomUUID() + "/playback")
                .header("Authorization", "Bearer " + token("HEAD_NURSE")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  private String token(String role) {
    return tokenService
        .issue(new NurseRef(STAFF_ID, "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }

  private static String fixture() throws Exception {
    return new ClassPathResource(FIXTURE).getContentAsString(StandardCharsets.UTF_8);
  }
}
