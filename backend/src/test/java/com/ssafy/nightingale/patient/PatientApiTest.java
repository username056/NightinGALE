package com.ssafy.nightingale.patient;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import com.ssafy.nightingale.ward.dto.LayoutDocument.Zone;
import com.ssafy.nightingale.ward.service.LayoutService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 환자 한 명(API-07): EMR 정보에 태그·마지막 위치를 붙이고, EMR 이 죽으면 마지막 명단으로 답한다. Mock EMR 은 가짜로 바꾼다. */
class PatientApiTest extends AbstractIntegrationTest {

  @Autowired private WebApplicationContext context;
  @Autowired private DeviceService deviceService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private EmrPatientService emrPatientService;
  @Autowired private LivePositions livePositions;
  @Autowired private LayoutService layoutService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  /** 캐시에 없는 환자는 EMR 에 한 명 조회하고, 그 병동(ward-3) 명단을 읽어 캐시에 넣는다. */
  @Test
  void returnsEmrInfoWithTheLinkedTag() throws Exception {
    EmrPatient patient = patient();
    given(emrPatientClient.find(patient.emrPatientId())).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted("ward-3")).willReturn(List.of(patient));

    mockMvc
        .perform(get("/api/patients/" + patient.emrPatientId()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.emrPatientId").value(patient.emrPatientId()))
        .andExpect(jsonPath("$.name").value("이순자"))
        .andExpect(jsonPath("$.birthDate").value("1941-03-02"))
        .andExpect(jsonPath("$.roomName").value("305호"))
        .andExpect(jsonPath("$.bedNo").value(3))
        .andExpect(jsonPath("$.fallHighRisk").value(true))
        .andExpect(jsonPath("$.diagnosis").value("알츠하이머 치매"))
        .andExpect(jsonPath("$.status").value("ADMITTED"))
        .andExpect(jsonPath("$.tagId").doesNotExist())
        .andExpect(jsonPath("$.emrStale").value(false))
        .andExpect(jsonPath("$.emrFetchedAt").isString());

    String tag = newTag();
    patientLinkService.link(tag, patient.emrPatientId());
    mockMvc
        .perform(get("/api/patients/" + patient.emrPatientId()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tagId").value(tag))
        .andExpect(jsonPath("$.position").doesNotExist());
  }

  /** 연결된 태그의 메모리 마지막 위치가 position 으로 나온다. 구역 이름은 태그 병동 도면에서 찾는다 */
  @Test
  void positionIsTheLinkedTagsLastPositionWithTheZoneName() throws Exception {
    EmrPatient patient = patient();
    given(emrPatientClient.find(patient.emrPatientId())).willReturn(Optional.of(patient));
    given(emrPatientClient.listAdmitted("ward-3")).willReturn(List.of(patient));
    String tag = newTag();
    patientLinkService.link(tag, patient.emrPatientId());
    Zone zone = layoutService.active("ward-3").zones().get(0);
    String zoneName = zone.label() != null ? zone.label() : zone.roomName();
    Instant measuredAt = Instant.parse("2026-11-11T05:00:00Z");
    track(tag, patient.emrPatientId(), 3.5, 2.0, zone.id(), PositionState.VALID, measuredAt, false);

    try {
      mockMvc
          .perform(get("/api/patients/" + patient.emrPatientId()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.position.x").value(3.5))
          .andExpect(jsonPath("$.position.y").value(2.0))
          .andExpect(jsonPath("$.position.zoneId").value(zone.id()))
          .andExpect(jsonPath("$.position.zoneName").value(zoneName))
          .andExpect(jsonPath("$.position.state").value("valid"))
          .andExpect(jsonPath("$.position.measuredAt").value("2026-11-11T05:00:00Z"))
          .andExpect(jsonPath("$.position.source").value("AUTO"));

      // 30초 끊겨 unknown 이 되면 좌표 없이 상태만, 재생 위치면 REPLAY
      track(tag, patient.emrPatientId(), null, null, null, PositionState.UNKNOWN, measuredAt, true);
      mockMvc
          .perform(get("/api/patients/" + patient.emrPatientId()))
          .andExpect(jsonPath("$.position.state").value("unknown"))
          .andExpect(jsonPath("$.position.x").doesNotExist())
          .andExpect(jsonPath("$.position.zoneName").doesNotExist())
          .andExpect(jsonPath("$.position.source").value("REPLAY"));
      // 태그를 옮긴 직후 앞 환자 위치를 숨기는 경우는 PatientQueryServiceTest(단위). 여기서는 1초 연결 동기화(PatientLinkSync)가
      // 메모리 환자를 DB 연결로 되돌려 결과가 흔들린다
    } finally {
      livePositions.compute(tag, before -> null);
    }
  }

  private void track(
      String tag,
      String emrPatientId,
      Double x,
      Double y,
      String zoneId,
      PositionState state,
      Instant measuredAt,
      boolean replay) {
    PositionUpdated last =
        new PositionUpdated(
            tag, TargetKind.PATIENT_TAG, emrPatientId, x, y, zoneId, state, measuredAt, replay);
    livePositions.compute(tag, before -> new Tracked(last, Instant.now(), Instant.now(), "ward-3"));
  }

  @Test
  void unknownPatientIsNotFound() throws Exception {
    given(emrPatientClient.find(anyString())).willReturn(Optional.empty());

    mockMvc
        .perform(get("/api/patients/P-no-such"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PATIENT_NOT_FOUND"));
  }

  @Test
  void whenEmrIsDownTheLastRosterAnswersWithStaleFlag() throws Exception {
    String ward = "ward-" + UUID.randomUUID().toString().substring(0, 8);
    EmrPatient patient = patient();
    given(emrPatientClient.listAdmitted(ward)).willReturn(List.of(patient));
    emrPatientService.refresh(ward, Instant.now());

    given(emrPatientClient.listAdmitted(ward)).willThrow(new EmrUnavailableException());
    given(emrPatientClient.find(anyString())).willThrow(new EmrUnavailableException());
    emrPatientService.refresh(ward, Instant.now());

    mockMvc
        .perform(get("/api/patients/" + patient.emrPatientId()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("이순자"))
        .andExpect(jsonPath("$.emrStale").value(true));
    mockMvc
        .perform(get("/api/patients/P-not-in-roster"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("EMR_UNAVAILABLE"));
  }

  private static EmrPatient patient() {
    return new EmrPatient(
        "P-" + UUID.randomUUID().toString().substring(0, 8),
        "ward-3",
        "이순자",
        LocalDate.of(1941, 3, 2),
        "F",
        "305호",
        3,
        true,
        "알츠하이머 치매",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }

  private String newTag() {
    String code = "emr-" + UUID.randomUUID().toString().substring(0, 8);
    return deviceService
        .register(new DeviceRegisterRequest(code, "patient_tag", null, null, "ward-3", null))
        .getCode();
  }
}
