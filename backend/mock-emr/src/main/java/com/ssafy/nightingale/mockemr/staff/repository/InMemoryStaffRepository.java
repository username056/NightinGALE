package com.ssafy.nightingale.mockemr.staff.repository;

import com.ssafy.nightingale.mockemr.common.config.MockEmrProperties;
import com.ssafy.nightingale.mockemr.common.seed.SeedLoader;
import com.ssafy.nightingale.mockemr.staff.domain.Staff;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 기동 때 {@code mock-emr.seed.staff} 를 읽어 메모리에 둔다. loginId 가 겹치면 기동을 멈춘다. */
@Repository
public class InMemoryStaffRepository implements StaffRepository {

  // 계정은 실행 중에 바뀌지 않으므로 읽기 전용 맵
  private final Map<String, Staff> byLoginId;

  public InMemoryStaffRepository(MockEmrProperties properties, ObjectMapper objectMapper) {
    this.byLoginId =
        Map.copyOf(
            SeedLoader.load(
                properties.seed().staff(),
                objectMapper,
                new TypeReference<List<Staff>>() {},
                Staff::loginId,
                "직원 시드"));
  }

  @Override
  public Optional<Staff> findByLoginId(String loginId) {
    return Optional.ofNullable(byLoginId.get(loginId));
  }

  @Override
  public List<Staff> findByWardId(String wardId) {
    return byLoginId.values().stream()
        .filter(staff -> staff.wardId().equals(wardId))
        .sorted(Comparator.comparing(Staff::staffId))
        .toList();
  }
}
