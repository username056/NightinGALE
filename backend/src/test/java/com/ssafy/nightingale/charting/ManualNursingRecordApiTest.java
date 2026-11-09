package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.emr.client.EmrNursingRecord;
import com.ssafy.nightingale.emr.client.NursingRecordSendError;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Certainty;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Failure;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult.Saved;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class ManualNursingRecordApiTest extends AbstractIntegrationTest {

  private static final String PATIENT_ID = "P-0003";
  private static final String STAFF_ID = "N-MANUAL-001";
  private static final Instant RECORDED_AT = Instant.parse("2026-11-09T06:30:00.123456789Z");

  @Autowired private WebApplicationContext context;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;
  private String nurseToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    nurseToken = tokenOf(STAFF_ID, "NURSE");
  }

  @Test
  void sendsCanonicalRecordWithJwtAuthorAndReturnsCreated() throws Exception {
    UUID clientRecordId = UUID.randomUUID();
    given(emrNursingRecordClient.send(any())).willReturn(new Saved("EMR-REC-0001"));

    create(clientRecordId, validFields())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.recordId").value("EMR-REC-0001"));

    ArgumentCaptor<EmrNursingRecord> captor = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient).send(captor.capture());
    assertThat(captor.getValue())
        .isEqualTo(
            new EmrNursingRecord(
                "MANUAL-" + clientRecordId,
                PATIENT_ID,
                STAFF_ID,
                Instant.parse("2026-11-09T06:30:00.123Z"),
                "ROUNDING",
                List.of(
                    new EmrNursingRecord.Field("focus", "두통"),
                    new EmrNursingRecord.Field("data", ""),
                    new EmrNursingRecord.Field("action", ""),
                    new EmrNursingRecord.Field("response", "안정")),
                "NIGHTINGALE"));
  }

  @Test
  void reusesTheSameExternalIdForTheSameClientRecordId() throws Exception {
    UUID clientRecordId = UUID.randomUUID();
    given(emrNursingRecordClient.send(any())).willReturn(new Saved("EMR-REC-0002"));

    create(clientRecordId, validFields()).andExpect(status().isCreated());
    create(clientRecordId, validFields()).andExpect(status().isCreated());

    ArgumentCaptor<EmrNursingRecord> captor = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient, times(2)).send(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(EmrNursingRecord::externalId)
        .containsOnly("MANUAL-" + clientRecordId);
  }

  @Test
  void defaultsRecordedAtAndRejectsMoreThanFiveMinutesInTheFuture() throws Exception {
    given(emrNursingRecordClient.send(any())).willReturn(new Saved("EMR-REC-0003"));
    Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    createWithoutRecordedAt(UUID.randomUUID(), validFields()).andExpect(status().isCreated());

    Instant after = Instant.now();
    ArgumentCaptor<EmrNursingRecord> captor = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient).send(captor.capture());
    assertThat(captor.getValue().recordedAt()).isBetween(before, after);

    createAt(UUID.randomUUID(), validFields(), Instant.now().plus(Duration.ofMinutes(6)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details.recordedAt").exists());
    verify(emrNursingRecordClient, times(1)).send(any());
  }

  @Test
  void acceptsPastRecordedAtForLateEntry() throws Exception {
    given(emrNursingRecordClient.send(any())).willReturn(new Saved("EMR-REC-PAST"));
    Instant past = Instant.parse("2000-01-01T00:00:00Z");

    createAt(UUID.randomUUID(), validFields(), past).andExpect(status().isCreated());

    ArgumentCaptor<EmrNursingRecord> captor = ArgumentCaptor.forClass(EmrNursingRecord.class);
    verify(emrNursingRecordClient).send(captor.capture());
    assertThat(captor.getValue().recordedAt()).isEqualTo(past);
  }

  @Test
  void rejectsMissingUnknownAndDuplicateFieldsBeforeCallingEmr() throws Exception {
    create(UUID.randomUUID(), "[{\"fieldKey\":\"data\",\"value\":\"관찰\"}]")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FOCUS_REQUIRED"));
    create(
            UUID.randomUUID(),
            "[{\"fieldKey\":\"focus\",\"value\":\"관찰\"},{\"fieldKey\":\"memo\",\"value\":\"메모\"}]")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_RECORD_FIELD_UNKNOWN"))
        .andExpect(jsonPath("$.details.fieldKey").value("memo"));
    create(
            UUID.randomUUID(),
            "[{\"fieldKey\":\"focus\",\"value\":\"관찰\"},{\"fieldKey\":\"focus\",\"value\":\"중복\"}]")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_RECORD_FIELD_DUPLICATED"))
        .andExpect(jsonPath("$.details.fieldKey").value("focus"));

    verifyNoInteractions(emrNursingRecordClient);
  }

  @Test
  void rejectsFieldValuesLongerThanTheSharedLimits() throws Exception {
    create(
            UUID.randomUUID(),
            "[{\"fieldKey\":\"focus\",\"value\":\"%s\"}]"
                .formatted("가".repeat(ChartingFieldLimits.FOCUS_MAX_LENGTH + 1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FIELD_VALUE_TOO_LONG"))
        .andExpect(jsonPath("$.details.fieldKey").value("focus"))
        .andExpect(jsonPath("$.details.maxLength").value(ChartingFieldLimits.FOCUS_MAX_LENGTH));
    create(
            UUID.randomUUID(),
            "[{\"fieldKey\":\"focus\",\"value\":\"관찰\"},{\"fieldKey\":\"data\",\"value\":\"%s\"}]"
                .formatted("가".repeat(ChartingFieldLimits.OTHER_MAX_LENGTH + 1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CHARTING_FIELD_VALUE_TOO_LONG"))
        .andExpect(jsonPath("$.details.fieldKey").value("data"))
        .andExpect(jsonPath("$.details.maxLength").value(ChartingFieldLimits.OTHER_MAX_LENGTH));

    verifyNoInteractions(emrNursingRecordClient);
  }

  @Test
  void rejectsMalformedBodyForNurse() throws Exception {
    mockMvc
        .perform(
            post("/api/nursing-records")
                .header("Authorization", bearer(nurseToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));

    verifyNoInteractions(emrNursingRecordClient);
  }

  @ParameterizedTest
  @MethodSource("failures")
  void mapsEmrFailures(Failure failure, int httpStatus, String code) throws Exception {
    given(emrNursingRecordClient.send(any())).willReturn(failure);

    create(UUID.randomUUID(), validFields())
        .andExpect(status().is(httpStatus))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.details.error").value(failure.error().name()))
        .andExpect(jsonPath("$.details.retryable").value(failure.retryable()));
  }

  @Test
  void exposesRetryAfterForRateLimit() throws Exception {
    given(emrNursingRecordClient.send(any()))
        .willReturn(
            new Failure(
                NursingRecordSendError.RATE_LIMITED,
                Certainty.NOT_SAVED,
                true,
                Duration.ofSeconds(12)));

    create(UUID.randomUUID(), validFields())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"))
        .andExpect(jsonPath("$.details.retryAfterSeconds").value(12));
  }

  @Test
  void treatsMissingClientResultAsUnknown() throws Exception {
    given(emrNursingRecordClient.send(any())).willReturn(null);

    create(UUID.randomUUID(), validFields())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("CHARTING_MANUAL_RECORD_RESULT_UNKNOWN"))
        .andExpect(jsonPath("$.details.error").value("INVALID_RESPONSE"));
  }

  @Test
  void treatsClientExceptionAsUnknown() throws Exception {
    given(emrNursingRecordClient.send(any())).willThrow(new IllegalStateException("client bug"));

    create(UUID.randomUUID(), validFields())
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("CHARTING_MANUAL_RECORD_RESULT_UNKNOWN"))
        .andExpect(jsonPath("$.details.error").value("UNEXPECTED"));
  }

  @Test
  void enforcesNurseSecurityBeforeBodyValidation() throws Exception {
    String path = "/api/nursing-records";
    mockMvc
        .perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    mockMvc
        .perform(
            post(path)
                .header("Authorization", bearer(tokenOf(STAFF_ID, "HEAD_NURSE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  @Test
  void documentsTheApi() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/nursing-records'].post").exists())
        .andExpect(jsonPath("$.paths['/api/nursing-records'].post.responses['201']").exists())
        .andExpect(jsonPath("$.paths['/api/nursing-records'].post.responses['503']").exists())
        .andExpect(
            jsonPath("$.paths['/api/nursing-records'].post.description")
                .value(containsString("같은 내용")))
        .andExpect(
            jsonPath("$.paths['/api/nursing-records'].post.description")
                .value(containsString("templateType은 요청으로 받지 않는다")))
        .andExpect(
            jsonPath("$.paths['/api/nursing-records'].post.description")
                .value(containsString("과거 시각은 지연 입력을 위해 제한하지 않는다")))
        .andExpect(
            jsonPath("$.paths['/api/nursing-records'].post.description")
                .value(containsString("입력을 잠그고")))
        .andExpect(
            jsonPath("$.paths['/api/nursing-records'].post.description")
                .value(containsString("Focus는 40자, 나머지 필드는 1000자")));
  }

  private ResultActions create(UUID clientRecordId, String fields) throws Exception {
    return createAt(clientRecordId, fields, RECORDED_AT);
  }

  private ResultActions createAt(UUID clientRecordId, String fields, Instant recordedAt)
      throws Exception {
    String body =
        """
        {
          "clientRecordId":"%s",
          "emrPatientId":"%s",
          "recordedAt":"%s",
          "fields":%s
        }
        """
            .formatted(clientRecordId, PATIENT_ID, recordedAt, fields);
    return performCreate(body);
  }

  private ResultActions createWithoutRecordedAt(UUID clientRecordId, String fields)
      throws Exception {
    String body =
        """
        {
          "clientRecordId":"%s",
          "emrPatientId":"%s",
          "fields":%s
        }
        """
            .formatted(clientRecordId, PATIENT_ID, fields);
    return performCreate(body);
  }

  private ResultActions performCreate(String body) throws Exception {
    return mockMvc.perform(
        post("/api/nursing-records")
            .header("Authorization", bearer(nurseToken))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String validFields() {
    return "[{\"fieldKey\":\"response\",\"value\":\"안정\"},{\"fieldKey\":\"focus\",\"value\":\"두통\"}]";
  }

  private static Stream<Arguments> failures() {
    return Stream.of(
        Arguments.of(
            new Failure(NursingRecordSendError.VALIDATION_FAILED, Certainty.NOT_SAVED, false),
            400,
            "CHARTING_MANUAL_RECORD_REJECTED"),
        Arguments.of(
            new Failure(NursingRecordSendError.CLIENT_ERROR, Certainty.NOT_SAVED, false),
            400,
            "CHARTING_MANUAL_RECORD_REJECTED"),
        Arguments.of(
            new Failure(NursingRecordSendError.PATIENT_NOT_FOUND, Certainty.NOT_SAVED, false),
            404,
            "PATIENT_NOT_FOUND"),
        Arguments.of(
            new Failure(NursingRecordSendError.EXTERNAL_ID_CONFLICT, Certainty.UNKNOWN, false),
            409,
            "CHARTING_MANUAL_RECORD_ID_CONFLICT"),
        Arguments.of(
            new Failure(NursingRecordSendError.CONNECTION_REFUSED, Certainty.NOT_SAVED, true),
            503,
            "EMR_UNAVAILABLE"),
        Arguments.of(
            new Failure(NursingRecordSendError.TIMEOUT, Certainty.UNKNOWN, true),
            503,
            "CHARTING_MANUAL_RECORD_RESULT_UNKNOWN"),
        Arguments.of(
            new Failure(NursingRecordSendError.SERVER_ERROR, Certainty.UNKNOWN, true),
            503,
            "CHARTING_MANUAL_RECORD_RESULT_UNKNOWN"));
  }

  private String tokenOf(String staffId, String role) {
    return tokenService
        .issue(new NurseRef(staffId, "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }
}
