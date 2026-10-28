package com.ssafy.nightingale.mockemr.patient.repository;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.seed.SeedLoader;
import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 기동 때 {@code mock-emr.seed.patients} 를 읽어 메모리에 둔다. 환자 ID 가 겹치면 기동을 멈춘다. */
@Repository
public class InMemoryPatientRepository implements PatientRepository {

  private static final Comparator<Patient> BY_ROOM_AND_BED =
      Comparator.comparing(Patient::roomName).thenComparingInt(Patient::bedNo);

  // 2차(MEMR-04 수정)에서 값을 바꿔 넣으므로 동시 접근에 안전한 맵을 쓴다
  private final Map<String, Patient> byId;

  public InMemoryPatientRepository(MockEmrProperties properties, ObjectMapper objectMapper) {
    this.byId =
        new ConcurrentHashMap<>(
            SeedLoader.load(
                properties.seed().patients(),
                objectMapper,
                new TypeReference<List<Patient>>() {},
                Patient::emrPatientId,
                "환자 시드"));
  }

  @Override
  public List<Patient> findAdmittedByWard(String wardId) {
    return byId.values().stream()
        .filter(patient -> patient.isAdmittedIn(wardId))
        .sorted(BY_ROOM_AND_BED)
        .toList();
  }

  @Override
  public Optional<Patient> findById(String emrPatientId) {
    return Optional.ofNullable(byId.get(emrPatientId));
  }
}
