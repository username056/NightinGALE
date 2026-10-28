package com.ssafy.nightingale.mockemr.staff.service;

import com.ssafy.nightingale.mockemr.common.error.ErrorCode;
import com.ssafy.nightingale.mockemr.common.error.MockEmrException;
import com.ssafy.nightingale.mockemr.staff.dto.StaffResponse;
import com.ssafy.nightingale.mockemr.staff.repository.StaffRepository;
import org.springframework.stereotype.Service;

/** 직원 계정 확인. 토큰은 만들지 않는다(우리 서버가 확인 결과를 보고 발급한다). */
@Service
public class AuthService {

  private final StaffRepository staffRepository;

  public AuthService(StaffRepository staffRepository) {
    this.staffRepository = staffRepository;
  }

  public StaffResponse verify(String loginId, String password) {
    return staffRepository
        .findByLoginId(loginId)
        .filter(staff -> staff.passwordMatches(password))
        .map(StaffResponse::from)
        .orElseThrow(() -> new MockEmrException(ErrorCode.LOGIN_FAILED, "아이디 또는 비밀번호가 틀렸습니다."));
  }
}
