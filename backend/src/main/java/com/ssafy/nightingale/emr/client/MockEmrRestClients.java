package com.ssafy.nightingale.emr.client;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Mock EMR 을 부르는 {@link RestClient}. 주소·대기 한도는 {@code nightingale.emr.*}. */
final class MockEmrRestClients {

  private MockEmrRestClients() {}

  static RestClient create(NightingaleProperties.Emr emr) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(emr.timeout());
    factory.setReadTimeout(emr.timeout());
    return RestClient.builder().baseUrl(emr.baseUrl()).requestFactory(factory).build();
  }
}
