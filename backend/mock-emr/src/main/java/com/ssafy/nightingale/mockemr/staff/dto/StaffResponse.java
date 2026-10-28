package com.ssafy.nightingale.mockemr.staff.dto;

import com.ssafy.nightingale.mockemr.staff.domain.Staff;
import com.ssafy.nightingale.mockemr.staff.domain.StaffRole;

/** 계정 확인 결과(MEMR-01). 비밀번호·loginId 는 넣지 않는다. */
public record StaffResponse(String staffId, String name, StaffRole role, String wardId) {

  public static StaffResponse from(Staff staff) {
    return new StaffResponse(staff.staffId(), staff.name(), staff.role(), staff.wardId());
  }
}
