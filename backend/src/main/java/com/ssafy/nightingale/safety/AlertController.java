package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.safety.dto.AlertConfirmRequest;
import com.ssafy.nightingale.safety.dto.AlertConfirmResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 경보 처리(앱·대시보드).
 *
 * <p>상태 확인(OPEN 만), 유형별 결과값 검사, 낙상 후처리 초안 생성은 ERD 확정 후 구현한다(S15P31C101-424). 지금은 요청 검증 후 예시 형태의 응답만
 * 돌려준다.
 */
@Tag(name = "경보", description = "ALM 경보 확인")
@RestController
@RequestMapping("/api/alerts")
public class AlertController {

  @Operation(
      summary = "ALM-04 경보 현장 확인",
      description = "권한: NURSE. result=FALL 이면 낙상 후처리 초안 ID 가 온다.")
  @ApiResponse(responseCode = "200", description = "확인 처리됨")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping("/{alertId}/confirm")
  public AlertConfirmResponse confirm(
      @PathVariable UUID alertId, @Valid @RequestBody AlertConfirmRequest request) {
    UUID draftId = request.result() == ConfirmResult.FALL ? UUID.randomUUID() : null;
    return new AlertConfirmResponse(alertId, AlertStatus.CONFIRMED, draftId);
  }
}
