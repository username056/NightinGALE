package com.ssafy.nightingale.patient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.dto.PatientChangedPayload;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 환자–태그 연결·해제와 태그 → 환자 찾기, 연결이 바뀌면 태그 병동으로 보내는 patient.changed. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class PatientLinkApiTest {

  private static final String WARD = "ward-2";

  @Autowired private WebApplicationContext context;
  @Autowired private DeviceService deviceService;
  @Autowired private PatientLinkService patientLinkService;
  @MockitoSpyBean private RealtimePublisher realtimePublisher;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void linkedTagResolvesToThePatientAndTellsTheWard() throws Exception {
    String tag = newTag("patient_tag");
    String patient = newPatient();

    link(tag, patient)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tagId").value(tag))
        .andExpect(jsonPath("$.emrPatientId").value(patient))
        .andExpect(jsonPath("$.linkId").isNotEmpty());

    assertThat(patientLinkService.resolveTag(tag)).contains(patient);
    assertThat(patientLinkService.tagOf(patient)).contains(tag);
    verify(realtimePublisher).broadcast(WARD, MessageTypes.PATIENT_CHANGED, linked(patient));
    mockMvc
        .perform(get("/api/devices/" + tag))
        .andExpect(jsonPath("$.emrPatientId").value(patient));
  }

  @Test
  void linkingTheSamePatientAgainKeepsTheLink() throws Exception {
    String tag = newTag("patient_tag");
    String patient = newPatient();
    String first = linkId(link(tag, patient));

    assertThat(linkId(link(tag, patient))).isEqualTo(first);
    verify(realtimePublisher, times(1))
        .broadcast(WARD, MessageTypes.PATIENT_CHANGED, linked(patient));
  }

  @Test
  void tagOfAnotherPatientMustBeUnlinkedFirst() throws Exception {
    String tag = newTag("patient_tag");
    String patient = newPatient();
    link(tag, patient).andExpect(status().isOk());
    String other = newPatient();

    link(tag, other)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PATIENT_LINK_TAG_IN_USE"));

    assertThat(patientLinkService.resolveTag(tag)).contains(patient);
    verify(realtimePublisher, never()).broadcast(WARD, MessageTypes.PATIENT_CHANGED, linked(other));
  }

  @Test
  void unlinkKeepsTheHistoryForPastTimes() throws Exception {
    String tag = newTag("patient_tag");
    String patient = newPatient();
    Instant linkedAt =
        Instant.parse(
            JsonPath.read(
                link(tag, patient).andReturn().getResponse().getContentAsString(), "$.linkedAt"));

    mockMvc.perform(delete(path(tag))).andExpect(status().isNoContent());

    UUID deviceId = deviceService.get(tag).getId();
    assertThat(patientLinkService.resolveTag(tag)).isEmpty();
    assertThat(patientLinkService.tagOf(patient)).isEmpty();
    assertThat(patientLinkService.patientAt(deviceId, linkedAt)).contains(patient);
    assertThat(patientLinkService.patientAt(deviceId, Instant.now())).isEmpty();
    verify(realtimePublisher).broadcast(WARD, MessageTypes.PATIENT_CHANGED, unlinked(patient));

    // 연결이 없어도 204, 알림은 없다. 해제한 태그는 다른 환자에 다시 연결할 수 있다
    mockMvc.perform(delete(path(tag))).andExpect(status().isNoContent());
    verify(realtimePublisher, times(1))
        .broadcast(WARD, MessageTypes.PATIENT_CHANGED, unlinked(patient));
    link(tag, newPatient()).andExpect(status().isOk());
  }

  @Test
  void onlyPatientTagsCanBeLinked() throws Exception {
    link(newTag("anchor"), newPatient())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PATIENT_LINK_NOT_PATIENT_TAG"));
  }

  @Test
  void unknownTagIsNotFound() throws Exception {
    link("no-such-tag", newPatient())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
    mockMvc
        .perform(delete(path("no-such-tag")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
    assertThat(patientLinkService.resolveTag("no-such-tag")).isEmpty();
  }

  @Test
  void missingPatientIsRejected() throws Exception {
    mockMvc
        .perform(
            put(path(newTag("patient_tag"))).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  private ResultActions link(String tag, String emrPatientId) throws Exception {
    return mockMvc.perform(
        put(path(tag))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"emrPatientId\": \"%s\"}".formatted(emrPatientId)));
  }

  private static String linkId(ResultActions result) throws Exception {
    return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.linkId");
  }

  private String newTag(String kind) {
    String code = "link-" + UUID.randomUUID().toString().substring(0, 8);
    Device device =
        deviceService.register(new DeviceRegisterRequest(code, kind, null, null, WARD, null));
    return device.getCode();
  }

  private static PatientChangedPayload linked(String emrPatientId) {
    return new PatientChangedPayload(List.of(emrPatientId), "TAG_LINKED");
  }

  private static PatientChangedPayload unlinked(String emrPatientId) {
    return new PatientChangedPayload(List.of(emrPatientId), "TAG_UNLINKED");
  }

  private static String newPatient() {
    return "P-" + UUID.randomUUID().toString().substring(0, 8);
  }

  private static String path(String tag) {
    return "/api/devices/" + tag + "/patient-link";
  }
}
