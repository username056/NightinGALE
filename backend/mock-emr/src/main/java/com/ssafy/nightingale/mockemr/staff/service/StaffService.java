package com.ssafy.nightingale.mockemr.staff.service;

import com.ssafy.nightingale.mockemr.staff.dto.StaffResponse;
import com.ssafy.nightingale.mockemr.staff.repository.StaffRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** 직원 명단 조회. */
@Service
public class StaffService {

  private final StaffRepository staffRepository;

  public StaffService(StaffRepository staffRepository) {
    this.staffRepository = staffRepository;
  }

  /** 병동 직원. 직원 ID 순. 모르는 병동이면 빈 목록 */
  public List<StaffResponse> listByWard(String wardId) {
    return staffRepository.findByWardId(wardId).stream().map(StaffResponse::from).toList();
  }
}
