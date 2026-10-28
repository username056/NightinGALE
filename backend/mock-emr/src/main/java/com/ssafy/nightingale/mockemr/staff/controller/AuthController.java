package com.ssafy.nightingale.mockemr.staff.controller;

import com.ssafy.nightingale.mockemr.staff.dto.StaffResponse;
import com.ssafy.nightingale.mockemr.staff.dto.VerifyRequest;
import com.ssafy.nightingale.mockemr.staff.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "계정", description = "직원 계정 확인")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

  private final AuthService authService;

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  @Operation(summary = "아이디·비밀번호 확인 (MEMR-01)", description = "맞으면 직원 정보, 틀리면 401 LOGIN_FAILED")
  @PostMapping("/verify")
  public StaffResponse verify(@Valid @RequestBody VerifyRequest request) {
    return authService.verify(request.loginId(), request.password());
  }
}
