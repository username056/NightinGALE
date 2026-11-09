package com.ssafy.nightingale.mockemr.staff.controller;

import com.ssafy.nightingale.mockemr.staff.dto.StaffResponse;
import com.ssafy.nightingale.mockemr.staff.service.StaffService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "계정", description = "직원 계정 확인")
@RestController
@RequestMapping("/api/staff")
public class StaffController {

  private final StaffService staffService;

  public StaffController(StaffService staffService) {
    this.staffService = staffService;
  }

  @Operation(
      summary = "병동 직원 명단 (MEMR-08)",
      description = "직원 ID 순. 비밀번호·loginId 는 넣지 않는다. 모르는 병동이면 빈 배열. wardId 가 없거나 비었으면 400")
  @GetMapping
  public List<StaffResponse> list(
      @Parameter(example = "ward-3") @RequestParam @NotBlank(message = "wardId 를 입력하세요.")
          String wardId) {
    return staffService.listByWard(wardId);
  }
}
