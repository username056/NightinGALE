package com.ssafy.nightingale.nurse.controller;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.dto.LoginRequest;
import com.ssafy.nightingale.nurse.dto.LoginResponse;
import com.ssafy.nightingale.nurse.dto.NurseResponse;
import com.ssafy.nightingale.nurse.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증", description = "간호사 로그인(COM-01). 계정은 Mock EMR 이 확인하고 서버가 토큰을 발급한다")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

  private final AuthService authService;

  @Operation(
      summary = "로그인 (API-01)",
      description =
          "Mock EMR 에서 계정을 확인하고 13시간짜리 토큰을 준다(근무조 12시간 + 교대 여유). shift 를 빼면 현재 시각으로 정한다. "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 NURSE_LOGIN_FAILED, 503 EMR_UNAVAILABLE")
  @PostMapping("/login")
  public LoginResponse login(@Valid @RequestBody LoginRequest request) {
    return authService.login(request);
  }

  @Operation(summary = "내 정보 (API-02)", description = "토큰의 간호사 정보. 오류: 401 COMMON_UNAUTHORIZED")
  @SecurityRequirement(name = "bearer")
  @GetMapping("/me")
  public NurseResponse me(@AuthenticationPrincipal NurseRef nurse) {
    // permit-all(local) 에서는 토큰 없이도 여기까지 오므로 직접 막는다
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return authService.me(nurse);
  }
}
