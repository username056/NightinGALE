package com.ssafy.nightingale.task.controller;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.task.dto.PendingListResponse;
import com.ssafy.nightingale.task.service.PendingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 병동 미처리 목록(S15P31C101-593) */
@Tag(name = "미처리", description = "병동 미처리 업무 목록")
@RestController
@RequiredArgsConstructor
public class PendingController {

  private final PendingService pendingService;

  @Operation(
      summary = "병동 미처리 목록",
      description =
          "권한: NURSE, 토큰의 병동과 같은 병동만(다르면 403). 항목 kind: unconfirmed_event(현장 확인 전 경보. 간호사가 도착한 낙상 경보는 대응 중이라 뺀다), "
              + "binding_needed(환자 미정 초안, 접수 간호사 병동 기준), draft_review(확정 전 초안), "
              + "uncopied_record(자동 전송 실패가 확실해 수동 복사가 필요한 초안). "
              + "저장 여부를 모르는 SEND_UNKNOWN 초안은 넣지 않고 환자별 초안 목록의 다시 보내기로 처리한다. "
              + "charting.* 실시간 알림이나 재연결 뒤 다시 부른다. "
              + "오류: 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 WARD_NOT_FOUND, 503 EMR_UNAVAILABLE",
      security = @SecurityRequirement(name = "bearer"))
  @GetMapping("/api/wards/{wardId}/pending")
  public PendingListResponse pending(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Parameter(description = "EMR 병동 코드", example = "ward-3") @PathVariable String wardId) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    // - WebSocket 연결과 같은 규칙: 토큰 병동 밖은 거절
    if (!wardId.equals(nurse.wardId())) {
      throw new BusinessException(ErrorCode.COMMON_FORBIDDEN);
    }
    return pendingService.find(wardId);
  }
}
