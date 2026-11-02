package com.ssafy.nightingale.mockemr.reset.controller;

import com.ssafy.nightingale.mockemr.reset.service.ResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "초기화", description = "Mock EMR 전용. 명세(MEMR)에는 없다")
@RestController
public class ResetController {

  private final ResetService resetService;

  public ResetController(ResetService resetService) {
    this.resetService = resetService;
  }

  @Operation(
      summary = "처음 상태로",
      description =
          "받은 간호기록을 모두 지우고 환자를 시드 값으로 되돌린다. 다음 기록 ID 는 EMR-REC-0001 부터 다시 붙는다. "
              + "명단 화면의 '처음 상태로' 버튼이 부른다")
  @PostMapping("/admin/reset")
  public ResponseEntity<Void> reset() {
    resetService.reset();
    return ResponseEntity.noContent().build();
  }
}
