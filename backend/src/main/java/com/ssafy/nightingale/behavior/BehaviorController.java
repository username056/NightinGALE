package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.behavior.dto.MobilityHistoryResponse;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 환자 이동 지표·판정 조회(웹 환자 화면, 앱 환자 카드). */
@Tag(name = "이상행동", description = "보행 속도·활동 범위의 하루 지표와 판정(S15P31C101-453)")
@RestController
@RequestMapping("/api/patients/{emrPatientId}/mobility")
@RequiredArgsConstructor
public class BehaviorController {

  static final int MAX_DAYS = 60;

  private final BehaviorQueryService queryService;
  private final EmrPatientService emrPatientService;

  @Operation(
      summary = "환자 이동 지표·판정 조회",
      description =
          "권한: NURSE. 어제까지 days 일(기본 14, 최대 60)의 하루 집계(보행 속도, 이동 거리, 회전 반경 등)와 판정(주의·변화·복귀)을 "
              + "돌려준다. 기준선이 7일 미만이면 baselineStatus 가 learning 이고 판정이 없다. "
              + "오류: 400 COMMON_INVALID_REQUEST(days 범위), 401, 404 PATIENT_NOT_FOUND(없거나 다른 병동 환자)",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(responseCode = "200")
  @ApiResponse(responseCode = "404", description = "없거나 다른 병동의 환자")
  @GetMapping
  public MobilityHistoryResponse history(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String emrPatientId,
      @RequestParam(defaultValue = "14") int days) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    if (days < 1 || days > MAX_DAYS) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, "days 는 1~" + MAX_DAYS + " 이어야 합니다.");
    }
    EmrPatient patient =
        emrPatientService
            .find(emrPatientId)
            .orElseThrow(() -> new BusinessException(ErrorCode.PATIENT_NOT_FOUND));
    if (!Objects.equals(patient.wardId(), nurse.wardId())) {
      throw new BusinessException(ErrorCode.PATIENT_NOT_FOUND);
    }
    return queryService.history(emrPatientId, days);
  }
}
