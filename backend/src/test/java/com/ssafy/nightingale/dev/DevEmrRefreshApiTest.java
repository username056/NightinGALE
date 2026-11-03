package com.ssafy.nightingale.dev;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.patient.dto.PatientChangedPayload;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * EMR 명단 즉시 다시 읽기(API-11). 재생 도구 키로만 호출 가능. 바뀐 환자는 patient.changed 로 알리고, EMR 이 죽으면 마지막 명단을 그대로 둔다.
 * Mock EMR 은 가짜로 바꾼다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DevEmrRefreshApiTest {

  private static final String PATH = "/api/internal/dev/emr/refresh";
  private static final String REPLAY_KEY = "test-replay-service-key";

  @Autowired private WebApplicationContext context;
  @Autowired private EmrPatientService emrPatientService;
  @MockitoBean private EmrPatientClient emrPatientClient;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void refreshReportsChangedPatientsAndNotifiesTheWard() throws Exception {
    String ward = newWard();
    EmrPatient patient = patient(ward, 3);
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient));
    emrPatientService.refresh(ward, Instant.now());

    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient(patient, 2)));

    mockMvc
        .perform(post(PATH).param("wardId", ward).header("X-Service-Key", REPLAY_KEY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refreshedAt").isString())
        .andExpect(jsonPath("$.changed").value(true))
        .andExpect(jsonPath("$.emrStale").value(false))
        .andExpect(jsonPath("$.changedPatientIds[0]").value(patient.emrPatientId()));

    then(realtimePublisher)
        .should()
        .broadcast(
            eq(ward),
            eq(MessageTypes.PATIENT_CHANGED),
            argThat(
                payload ->
                    payload.equals(
                        new PatientChangedPayload(
                            List.of(patient.emrPatientId()), EmrPatientService.REASON_EMR_SYNC))));

    // 같은 명단을 다시 읽으면 바뀐 것이 없다
    mockMvc
        .perform(post(PATH).param("wardId", ward).header("X-Service-Key", REPLAY_KEY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.changed").value(false))
        .andExpect(jsonPath("$.changedPatientIds").isEmpty());
  }

  @Test
  void withoutWardIdRefreshesEveryWardInMemory() throws Exception {
    String ward = newWard();
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient(ward, 1)));
    emrPatientService.refresh(ward, Instant.now());

    mockMvc
        .perform(post(PATH).header("X-Service-Key", REPLAY_KEY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refreshedAt").isString());

    then(emrPatientClient).should(org.mockito.Mockito.atLeast(2)).listAdmitted(ward);
  }

  @Test
  void whenEmrIsDownTheLastRosterStaysAndStaleIsReported() throws Exception {
    String ward = newWard();
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient(ward, 1)));
    emrPatientService.refresh(ward, Instant.now());

    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());

    mockMvc
        .perform(post(PATH).param("wardId", ward).header("X-Service-Key", REPLAY_KEY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.changed").value(false))
        .andExpect(jsonPath("$.emrStale").value(true));
  }

  @Test
  void aWardNeverReadWhileEmrIsDownIsUnavailable() throws Exception {
    String ward = newWard();
    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());

    mockMvc
        .perform(post(PATH).param("wardId", ward).header("X-Service-Key", REPLAY_KEY))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  @Test
  void withoutServiceKeyIsUnauthorized() throws Exception {
    mockMvc
        .perform(post(PATH))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("SERVICE_KEY_INVALID"));
  }

  private static String newWard() {
    return "ward-" + UUID.randomUUID().toString().substring(0, 8);
  }

  private static EmrPatient patient(String ward, int bedNo) {
    return new EmrPatient(
        "P-" + UUID.randomUUID().toString().substring(0, 8),
        ward,
        "이OO",
        LocalDate.of(1941, 3, 2),
        "F",
        "305호",
        bedNo,
        true,
        "알츠하이머 치매",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.parse("2026-11-03T01:00:00Z"));
  }

  /** 같은 환자, 침상만 바꾼 값 */
  private static EmrPatient patient(EmrPatient p, int bedNo) {
    return new EmrPatient(
        p.emrPatientId(),
        p.wardId(),
        p.name(),
        p.birthDate(),
        p.sex(),
        p.roomName(),
        bedNo,
        p.fallHighRisk(),
        p.diagnosis(),
        p.admittedAt(),
        p.status(),
        p.updatedAt());
  }
}
