package com.ssafy.nightingale.mockemr.staff.repository;

import com.ssafy.nightingale.mockemr.staff.domain.Staff;
import java.util.List;
import java.util.Optional;

/** 직원 계정 저장소. 지금은 메모리 구현 하나뿐이고, 남겨야 할 일이 생기면 구현만 바꾼다. */
public interface StaffRepository {

  Optional<Staff> findByLoginId(String loginId);

  /** 병동 직원. 직원 ID 순. 모르는 병동이면 빈 목록 */
  List<Staff> findByWardId(String wardId);
}
