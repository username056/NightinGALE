package com.ssafy.nightingale.nurse.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.dto.LoginRequest;
import com.ssafy.nightingale.nurse.dto.LoginResponse;
import com.ssafy.nightingale.nurse.dto.NurseResponse;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 로그인(API-01)과 내 정보(API-02). 계정은 EMR 이 확인하고 우리는 토큰만 만든다. */
@Service
@RequiredArgsConstructor
public class AuthService {

  private final EmrStaffClient emrStaffClient;
  private final TokenService tokenService;
  private final ShiftPolicy shiftPolicy;
  private final NightingaleProperties props;

  public LoginResponse login(LoginRequest request) {
    EmrStaff staff =
        emrStaffClient
            .verify(request.loginId(), request.password())
            .orElseThrow(() -> new BusinessException(ErrorCode.NURSE_LOGIN_FAILED));
    Instant now = Instant.now();
    Shift shift = request.shift() != null ? request.shift() : shiftPolicy.shiftAt(now);
    NurseRef nurse =
        new NurseRef(staff.staffId(), staff.name(), staff.role(), staff.wardId(), shift);
    TokenService.IssuedToken token = tokenService.issue(nurse, now);
    return new LoginResponse(token.value(), "Bearer", token.expiresAt(), me(nurse));
  }

  public NurseResponse me(NurseRef nurse) {
    return NurseResponse.of(nurse, phoneDeviceId(nurse.staffId()));
  }

  private String phoneDeviceId(String staffId) {
    Map<String, String> phones = props.nurse().phoneDevices();
    return phones == null ? null : phones.get(staffId);
  }
}
