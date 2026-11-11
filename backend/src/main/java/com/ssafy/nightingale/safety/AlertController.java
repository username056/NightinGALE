package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.safety.dto.AlertConfirmRequest;
import com.ssafy.nightingale.safety.dto.AlertConfirmResponse;
import com.ssafy.nightingale.safety.dto.AlertPageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 경보 처리(앱·대시보드)
 *
 * <ul>
 *   <li>ALM-04 현장 확인(S15P31C101-596)
 *   <li>역할 검사(NURSE)는 {@code SecurityConfig} 가 본문 검증보다 먼저
 * </ul>
 */
@Tag(name = "경보", description = "ALM 경보 확인")
@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
public class AlertController {

  private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

  private final AlertService alertService;
  private final AlertQueryService alertQueryService;

  @Operation(
      summary = "병동 경보 목록 조회",
      description =
          "권한: NURSE. 로그인 간호사의 병동 경보를 발생 시각 최신순으로 조회한다. "
              + "emrPatientId를 주면 그 환자 경보만 조회한다. OPEN·CONFIRMED·CLOSED를 모두 포함한다. "
              + "page는 0부터, size는 1~100(기본 50).",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = AlertPageResponse.class)))
  @ApiResponse(responseCode = "400", description = "빈 환자 ID 또는 잘못된 page·size")
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "토큰의 병동을 찾을 수 없음")
  @GetMapping
  public AlertPageResponse list(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @RequestParam(required = false) String emrPatientId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return alertQueryService.find(nurse.wardId(), emrPatientId, page, size);
  }

  @Operation(
      summary = "ALM-04 경보 현장 확인",
      description =
          "권한: NURSE(다른 역할은 403). OPEN 경보에 결과·확인자·시각을 남긴다. "
              + "FALL 은 CONFIRMED(closedAt null, 낙상 후속 기록 초안 확정 때 CLOSED). "
              + "앱은 FALL 을 누르지 않고 구술을 자동으로 붙이므로, OPEN 경보도 후속 기록 확정 때 바로 FALL 로 CLOSED 된다. "
              + "NOT_FALL 은 오경보라 후처리 없이 바로 CLOSED(closedAt = confirmedAt). "
              + "경보 종류마다 받는 결과가 다르다: 낙상·낙상 의심은 FALL·NOT_FALL, 위험 구역 접근(exit_approach)은 CHECKED 만"
              + "(확인하면 바로 CLOSED). 종류에 맞지 않는 결과는 상태와 상관없이 409 ALERT_RESULT_NOT_ALLOWED. "
              + "같은 결과로 다시 보내면 상태(CONFIRMED·CLOSED)와 상관없이 처음 기록 그대로 200(재시도 안전). "
              + "다른 결과로 다시 보내면 409. "
              + "누가 확인하든 막지 않고, 확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있으면 confirmedOnSite=true "
              + "(확인 뒤 2분 안에 방문이 잡혀도 true 로 바뀌고 safety.event.updated). "
              + "낙상 후속 기록은 이 API 가 만들지 않고 앱이 FALL_FOLLOWUP 구술 접수(alertId 포함)로 만든다. "
              + "대시보드의 '오경보로 종료'는 이 API 에 NOT_FALL 을 보낸 뒤 그 초안을 폐기한다. "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, "
              + "404 ALERT_NOT_FOUND, 409 ALERT_NOT_OPEN·ALERT_RESULT_NOT_ALLOWED",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      description = "FALL 확인 또는 NOT_FALL·CHECKED 확인·종료(재확인이면 처음 기록)",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"alertId":"0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f","status":"CONFIRMED",
                           "result":"FALL","confirmedAt":"2026-11-06T00:12:30Z","confirmedBy":"N-0001",
                           "closedAt":null}
                          """)))
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE 가 아님")
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"type":"about:blank","title":"Not Found","status":404,
                           "detail":"경보를 찾을 수 없습니다.","code":"ALERT_NOT_FOUND"}
                          """)))
  @ApiResponse(
      responseCode = "409",
      description = "다른 결과로 이미 확인함(결과 없이 닫힌 경보 포함)",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"type":"about:blank","title":"Conflict","status":409,
                           "detail":"열린 경보가 아니라 바꿀 수 없습니다.","code":"ALERT_NOT_OPEN"}
                          """)))
  @PostMapping("/{alertId}/confirm")
  public AlertConfirmResponse confirm(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID alertId,
      @Valid @RequestBody AlertConfirmRequest request) {
    // SecurityConfig 가 NURSE 만 통과시키므로 오지 않음. 설정이 빠졌을 때 500 대신 401
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return AlertConfirmResponse.from(
        alertService.confirm(alertId, request.result(), nurse.staffId()));
  }
}
