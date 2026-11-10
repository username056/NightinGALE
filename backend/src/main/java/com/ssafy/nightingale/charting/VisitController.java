package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.VisitEndRequest;
import com.ssafy.nightingale.charting.dto.VisitEndResponse;
import com.ssafy.nightingale.charting.dto.VisitStartRequest;
import com.ssafy.nightingale.charting.dto.VisitStartResponse;
import com.ssafy.nightingale.charting.service.VisitService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * VIS-01 방문 시작·종료(앱). 앱이 UWB 근접(30 cm·10초)으로 시작하고 멀어지면 끝낸다.
 *
 * <ul>
 *   <li>같은 간호사가 여러 환자 방문을 동시에 열어 둘 수 있다. 같은 환자를 다시 시작하면 열린 방문을 그대로 돌려준다
 *   <li>시작하면 그 환자의 열린 경보에 첫 도착을 남긴다
 *   <li>태그에 연결된 환자가 없어도 방문은 연다(앱 녹음이 방문에 묶여 있음). 초안은 환자 미정으로 간호사가 지정
 *   <li>30분이 지나도 열려 있으면 서버가 닫는다
 * </ul>
 */
@Tag(name = "방문", description = "VIS 방문 시작·종료")
@RestController
@RequestMapping("/api/visits")
@RequiredArgsConstructor
public class VisitController {

  private final VisitService visitService;

  @Operation(
      summary = "VIS-01 방문 시작",
      description =
          "권한: NURSE. 태그로 환자를 찾아 방문을 연다. 같은 간호사가 여러 환자 방문을 동시에 열어 둘 수 있고, "
              + "같은 환자의 열린 방문이 있으면 새로 만들지 않고 그 방문을 201 로 돌려준다(재전송 안전). "
              + "그 환자의 열린 경보 중 아직 아무도 도착하지 않은 것에 도착(arrivedAt·arrivedBy)을 남기고 "
              + "safety.event.updated 를 보낸다. 시작·종료는 visit.changed 로 알린다. "
              + "태그가 미등록이거나 환자와 연결돼 있지 않아도 방문은 열고 patientId=null 을 준다"
              + "(녹음·구술은 진행, 도착 기록·visit.changed 없음, 같은 태그로 다시 시작하면 그 방문). "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(responseCode = "201", description = "방문 시작됨(같은 환자 열린 방문이면 그 방문)")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public VisitStartResponse start(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Valid @RequestBody VisitStartRequest request) {
    return visitService.start(requireNurse(nurse), request);
  }

  @Operation(
      summary = "VIS-01 방문 종료",
      description =
          "권한: NURSE, 방문한 간호사 본인만. 이미 끝난 방문이면 그대로 200(재전송 안전). "
              + "종료 시각이 시작보다 이르면 시작 시각으로 맞춘다. "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, "
              + "403 COMMON_FORBIDDEN·VISIT_NOT_OWNED, 404 VISIT_NOT_FOUND",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(responseCode = "200", description = "방문 종료됨")
  @ApiResponse(responseCode = "400", description = "요청 값 오류")
  @ApiResponse(responseCode = "403", description = "다른 간호사의 방문")
  @ApiResponse(responseCode = "404", description = "없는 방문")
  @PostMapping("/{visitId}/end")
  public VisitEndResponse end(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID visitId,
      @Valid @RequestBody VisitEndRequest request) {
    return visitService.end(requireNurse(nurse), visitId, request);
  }

  /** SecurityConfig 가 NURSE 만 통과시키므로 오지 않는다. 설정이 빠졌을 때 500 대신 401 */
  private static NurseRef requireNurse(NurseRef nurse) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return nurse;
  }
}
