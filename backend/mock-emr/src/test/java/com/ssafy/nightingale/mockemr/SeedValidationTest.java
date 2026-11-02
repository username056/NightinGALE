package com.ssafy.nightingale.mockemr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import com.ssafy.nightingale.mockemr.patient.repository.PatientSeed;
import com.ssafy.nightingale.mockemr.staff.repository.InMemoryStaffRepository;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** 시드 실수는 기동 때 바로 드러나야 한다. 스프링 없이 시드와 저장소만 만든다. */
class SeedValidationTest {

  private final ObjectMapper objectMapper = JsonMapper.builder().build();

  @Test
  void duplicatePatientIdFailsStartup() {
    MockEmrProperties properties = properties(patients("P-0001", "P-0001"), staff("nurse01"));

    assertThatThrownBy(() -> new PatientSeed(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("P-0001");
  }

  @Test
  void duplicateLoginIdFailsStartup() {
    MockEmrProperties properties = properties(patients("P-0001"), staff("nurse01", "nurse01"));

    assertThatThrownBy(() -> new InMemoryStaffRepository(properties, objectMapper))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("nurse01");
  }

  @Test
  void seedFromOtherResourceIsUsed() {
    MockEmrProperties properties = properties(patients("P-0100", "P-0101"), staff("nurse09"));

    assertThat(new PatientSeed(properties, objectMapper).read())
        .extracting(Patient::emrPatientId)
        .containsExactly("P-0100", "P-0101");
    assertThat(new InMemoryStaffRepository(properties, objectMapper).findByLoginId("nurse09"))
        .isPresent();
  }

  private static MockEmrProperties properties(Resource patients, Resource staff) {
    return new MockEmrProperties(new MockEmrProperties.Seed(patients, staff), null);
  }

  private static Resource patients(String... ids) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < ids.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append(
              """
              {"emrPatientId":"%s","wardId":"ward-3","name":"테스트","birthDate":"1940-01-01",
               "sex":"F","roomName":"305호","bedNo":%d,"fallHighRisk":false,"diagnosis":"-",
               "admittedAt":"2026-10-01","status":"ADMITTED","updatedAt":"2026-10-28T00:00:00Z"}
              """
                  .formatted(ids[i], i + 1));
    }
    return json(json.append("]").toString());
  }

  private static Resource staff(String... loginIds) {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < loginIds.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append(
              """
              {"staffId":"N-%03d","loginId":"%s","password":"x","name":"테스트",
               "role":"NURSE","wardId":"ward-3"}
              """
                  .formatted(i + 1, loginIds[i]));
    }
    return json(json.append("]").toString());
  }

  private static Resource json(String json) {
    return new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8));
  }
}
