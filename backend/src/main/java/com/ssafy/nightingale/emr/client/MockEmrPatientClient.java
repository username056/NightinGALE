package com.ssafy.nightingale.emr.client;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Mock EMR(mock-emr/, 기본 8091)의 {@code GET /api/patients}(MEMR-02·03) 호출. */
@Slf4j
@Component
public class MockEmrPatientClient implements EmrPatientClient {

  private static final ParameterizedTypeReference<List<EmrPatient>> PATIENT_LIST =
      new ParameterizedTypeReference<>() {};

  private final RestClient restClient;

  public MockEmrPatientClient(NightingaleProperties props) {
    this.restClient = MockEmrRestClients.create(props.emr());
  }

  @Override
  public List<EmrPatient> listAdmitted(String wardId) {
    try {
      List<EmrPatient> patients =
          restClient
              .get()
              .uri(uri -> uri.path("/api/patients").queryParam("wardId", wardId).build())
              .retrieve()
              .body(PATIENT_LIST);
      return patients == null ? List.of() : patients;
    } catch (RestClientException e) {
      log.warn("Mock EMR patient list failed ward={}: {}", wardId, e.getMessage());
      throw new EmrUnavailableException();
    }
  }

  @Override
  public Optional<EmrPatient> find(String emrPatientId) {
    try {
      return Optional.ofNullable(
          restClient
              .get()
              .uri("/api/patients/{emrPatientId}", emrPatientId)
              .retrieve()
              .body(EmrPatient.class));
    } catch (HttpClientErrorException.NotFound e) {
      return Optional.empty();
    } catch (RestClientException e) {
      log.warn("Mock EMR patient lookup failed id={}: {}", emrPatientId, e.getMessage());
      throw new EmrUnavailableException();
    }
  }
}
