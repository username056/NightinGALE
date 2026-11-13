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
          "받은 간호기록을 모두 지우고 환자를 시드 값으로 되돌린 뒤, 간호기록 시드(출처 EMR)를 지금 기준 시각으로 다시 넣는다. "
              + "기록 ID 번호는 처음으로 돌아가지 않고 이어진다"
              + "(지운 기록의 ID 를 다른 기록에 다시 주지 않아, NightinGALE 서버가 이미 가진 기록 ID 와 겹치지 않는다). "
              + "화면 버튼은 없다(시연 중에 눌려 간호기록이 지워지지 않게). 서버 안 curl 이나 이 Swagger 에서 직접 부른다")
  @PostMapping("/admin/reset")
  public ResponseEntity<Void> reset() {
    resetService.reset();
    return ResponseEntity.noContent().build();
  }
}
