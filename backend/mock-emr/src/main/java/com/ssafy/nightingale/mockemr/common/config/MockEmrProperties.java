package com.ssafy.nightingale.mockemr.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/** application.yaml 의 {@code mock-emr.*} 설정. */
@ConfigurationProperties(prefix = "mock-emr")
public record MockEmrProperties(@DefaultValue Seed seed) {

  /** 기동 때 읽는 시드 JSON. {@code classpath:} 또는 {@code file:} 경로. */
  public record Seed(
      @DefaultValue("classpath:seed/patients.json") Resource patients,
      @DefaultValue("classpath:seed/staff.json") Resource staff) {}
}
