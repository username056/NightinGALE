package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.seed.SeedLoader;
import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 환자 시드 JSON({@code mock-emr.seed.patients}). 환자 ID 가 겹치면 예외를 던져 기동이나 초기화를 멈춘다. */
@Component
public class PatientSeed {

  private final Resource resource;
  private final ObjectMapper objectMapper;

  public PatientSeed(MockEmrProperties properties, ObjectMapper objectMapper) {
    this.resource = properties.seed().patients();
    this.objectMapper = objectMapper;
    // DB 에 환자가 있어 시드를 넣지 않을 때도 시드 실수는 기동 때 드러나게 한 번 읽는다
    read();
  }

  /** 시드 파일 순서대로. 부를 때마다 파일을 다시 읽으므로 초기화하면 고친 시드가 들어간다. */
  public List<Patient> read() {
    return List.copyOf(
        SeedLoader.load(
                resource,
                objectMapper,
                new TypeReference<List<Patient>>() {},
                Patient::emrPatientId,
                "환자 시드")
            .values());
  }
}
