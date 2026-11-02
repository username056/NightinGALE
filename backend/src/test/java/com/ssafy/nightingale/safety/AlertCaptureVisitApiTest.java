package com.ssafy.nightingale.safety;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 경보·구술·방문 API 골격의 요청 검증과 응답 형태(S15P31C101-424). 저장 로직은 아직 없다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AlertCaptureVisitApiTest {

  private static final String ALERT_ID = "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f";

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void confirmingAFallReturnsAFollowUpDraft() throws Exception {
    mockMvc
        .perform(json(post("/api/alerts/" + ALERT_ID + "/confirm"), "{\"result\": \"FALL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.alertId").value(ALERT_ID))
        .andExpect(jsonPath("$.status").value("CONFIRMED"))
        .andExpect(jsonPath("$.draftId").isNotEmpty());
  }

  @Test
  void confirmingWithAMalformedAlertIdIsRejected() throws Exception {
    mockMvc
        .perform(json(post("/api/alerts/101/confirm"), "{\"result\": \"FALL\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void confirmingANonFallHasNoDraft() throws Exception {
    mockMvc
        .perform(json(post("/api/alerts/" + ALERT_ID + "/confirm"), "{\"result\": \"NOT_FALL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.draftId").doesNotExist());
  }

  @Test
  void captureIsAccepted() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [], "alertId": null,
         "audio": {"audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c"},
         "utterances": [{"sequence": 1, "speakerLabel": "SPEAKER_1",
                         "speaker": "PATIENT", "text": "머리가 아파요.",
                         "startMs": 3000, "endMs": 7100, "confidence": 0.94}]}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.captureId").isNotEmpty());
  }

  @Test
  void captureWithoutUtterancesIsRejected() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [],
         "audio": {"audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c"},
         "utterances": []}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void captureWithAnInvalidUtteranceRangeIsRejected() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [],
         "audio": {"audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c"},
         "utterances": [{"sequence": 1, "speakerLabel": "SPEAKER_1",
                         "speaker": "UNKNOWN", "text": "머리가 아파요.",
                         "startMs": 8000, "endMs": 7000}]}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void captureWithoutAnAudioAssetIdIsRejected() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [],
         "audio": {},
         "utterances": [{"sequence": 1, "speakerLabel": "SPEAKER_1",
                         "speaker": "PATIENT", "text": "머리가 아파요.",
                         "startMs": 8000, "endMs": 11000}]}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void captureWithOutOfOrderSequencesIsRejected() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [],
         "audio": {"audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c"},
         "utterances": [{"sequence": 2, "speakerLabel": "SPEAKER_1",
                         "speaker": "PATIENT", "text": "머리가 아파요.",
                         "startMs": 3000, "endMs": 7000}]}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void captureWithOutOfOrderStartTimesIsRejected() throws Exception {
    String body =
        """
        {"clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
         "capturedAt": "2026-11-03T05:12:30Z", "templateType": "ROUNDING",
         "candidateTagIds": [],
         "audio": {"audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c"},
         "utterances": [
           {"sequence": 1, "speakerLabel": "SPEAKER_1", "speaker": "PATIENT",
            "text": "먼저 한 말", "startMs": 5000, "endMs": 8000},
           {"sequence": 2, "speakerLabel": "SPEAKER_2", "speaker": "NURSE",
            "text": "앞 시각으로 돌아간 말", "startMs": 3000, "endMs": 6000}
         ]}
        """;

    mockMvc
        .perform(json(post("/api/captures"), body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  @Test
  void validationHelperMethodsAreHiddenFromOpenApi() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.components.schemas.CaptureCreateRequest.properties.utteranceSequenceValid")
                .doesNotExist())
        .andExpect(
            jsonPath(
                    "$.components.schemas.CaptureCreateRequest.properties.utteranceStartOrderValid")
                .doesNotExist())
        .andExpect(
            jsonPath("$.components.schemas.UtteranceDto.properties.timeRangeValid").doesNotExist());
  }

  @Test
  void visitStartsAndEnds() throws Exception {
    String start =
        """
        {"tagId": "patient-tag-01", "startedAt": "2026-11-03T05:14:02Z", "source": "AUTO"}
        """;
    mockMvc
        .perform(json(post("/api/visits"), start))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.visitId").isNotEmpty());

    mockMvc
        .perform(
            json(
                post("/api/visits/7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e/end"),
                "{\"endedAt\": \"2026-11-03T05:19:14Z\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.visitId").value("7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e"));
  }

  private static MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder request, String body) {
    return request.contentType(MediaType.APPLICATION_JSON).content(body);
  }
}
