package com.ssafy.nightingale.emr.client;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Mock EMR(mock-emr/, 기본 8091)의 {@code GET /emr/nursing-records?emrPatientId=}(MEMR-06) 호출. 키는 필요
 * 없다(저장만 {@code X-API-KEY}).
 *
 * <p>404 는 EMR 이 모르는 환자라 empty. 그 밖의 실패(연결 실패, 시간 초과, 4xx·5xx, 응답 형식 오류)는 {@link
 * EmrUnavailableException}.
 */
@Slf4j
@Component
public class MockEmrNursingRecordReader implements EmrNursingRecordReader {

  static final String PATH = "/emr/nursing-records";

  private static final ParameterizedTypeReference<List<EmrSavedNursingRecord>> RECORD_LIST =
      new ParameterizedTypeReference<>() {};

  private final RestClient restClient;

  @Autowired
  public MockEmrNursingRecordReader(NightingaleProperties props) {
    this(MockEmrRestClients.create(props.emr()));
  }

  MockEmrNursingRecordReader(RestClient restClient) {
    this.restClient = restClient;
  }

  @Override
  public Optional<List<EmrSavedNursingRecord>> listByPatient(String emrPatientId) {
    try {
      List<EmrSavedNursingRecord> records =
          restClient
              .get()
              .uri(uri -> uri.path(PATH).queryParam("emrPatientId", emrPatientId).build())
              .retrieve()
              .body(RECORD_LIST);
      return Optional.of(records == null ? List.of() : List.copyOf(records));
    } catch (HttpClientErrorException.NotFound e) {
      return Optional.empty();
    } catch (RestClientException e) {
      log.warn("Mock EMR nursing record list failed id={}: {}", emrPatientId, e.getMessage());
      throw new EmrUnavailableException();
    }
  }
}
