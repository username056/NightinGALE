package com.ssafy.nightingale.mockemr.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * application.yaml 의 {@code mock-emr.*} 설정.
 *
 * @param apiKey 간호기록 저장(MEMR-05)에 필요한 {@code X-API-KEY}. 우리 서버의 {@code
 *     nightingale.emr.mock-api-key} 와 같은 값이어야 한다. 비어 있으면 저장 요청을 모두 거절한다
 */
@ConfigurationProperties(prefix = "mock-emr")
public record MockEmrProperties(@DefaultValue Seed seed, String apiKey) {

  /**
   * 기동 때 읽는 시드 JSON. {@code classpath:} 또는 {@code file:} 경로.
   *
   * @param nursingRecords 병동에서 EMR 에 직접 쓴 것으로 두는 지난 간호기록. 켤 때 아직 없는 기록만 넣고, 초기화하면 다시 넣는다
   */
  public record Seed(
      @DefaultValue("classpath:seed/patients.json") Resource patients,
      @DefaultValue("classpath:seed/staff.json") Resource staff,
      @DefaultValue("classpath:seed/nursing-records.json") Resource nursingRecords) {}
}
