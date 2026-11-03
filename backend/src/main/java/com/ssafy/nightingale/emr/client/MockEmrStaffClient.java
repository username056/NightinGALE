package com.ssafy.nightingale.emr.client;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Mock EMR(mock-emr/, 기본 8091)의 {@code POST /api/auth/verify}(MEMR-01) 호출. */
@Slf4j
@Component
public class MockEmrStaffClient implements EmrStaffClient {

  private final RestClient restClient;

  public MockEmrStaffClient(NightingaleProperties props) {
    this.restClient = MockEmrRestClients.create(props.emr());
  }

  @Override
  public Optional<EmrStaff> verify(String loginId, String password) {
    try {
      EmrStaff staff =
          restClient
              .post()
              .uri("/api/auth/verify")
              .body(new VerifyRequest(loginId, password))
              .retrieve()
              .body(EmrStaff.class);
      return Optional.ofNullable(staff);
    } catch (HttpClientErrorException.Unauthorized e) {
      return Optional.empty();
    } catch (RestClientException e) {
      log.warn("Mock EMR verify failed: {}", e.getMessage());
      throw new EmrUnavailableException();
    }
  }

  private record VerifyRequest(String loginId, String password) {}
}
