package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.ManualNursingRecordRequest;
import com.ssafy.nightingale.charting.dto.ManualNursingRecordResponse;
import com.ssafy.nightingale.charting.service.ManualNursingRecordService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 간호사가 초안 없이 직접 작성한 간호기록을 EMR에 전달한다. */
@Tag(name = "차팅", description = "CHT 구술 접수와 초안 검토")
@RestController
@RequestMapping("/api/nursing-records")
@RequiredArgsConstructor
public class ManualNursingRecordController {

  private final ManualNursingRecordService service;

  @Operation(
      summary = "간호기록 직접 작성",
      description =
          "권한: NURSE. ROUNDING 간호기록을 초안과 서버 DB를 거치지 않고 요청 스레드에서 EMR로 한 번 전달한다. "
              + "양식은 ROUNDING으로 고정되며 templateType은 요청으로 받지 않는다. "
              + "recordedAt은 생략하면 서버 시각이며 서버 시각보다 5분 넘게 미래면 거절한다. 과거 시각은 지연 입력을 위해 제한하지 않는다. "
              + "Focus는 40자, 나머지 필드는 1000자까지 입력할 수 있다. "
              + "저장 결과 불명(503)이면 입력을 잠그고 같은 clientRecordId와 같은 내용으로만 재전송해야 한다. "
              + "결과를 확인하기 전에 내용을 수정하거나 새 ID로 보내면 중복 기록이 생길 수 있다. "
              + "저장된 기록은 차팅 이력과 미처리 목록에 나타나지 않는다.",
      security = @SecurityRequirement(name = "bearer"))
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      required = true,
      content = @Content(examples = @ExampleObject(value = ManualNursingRecordApiExamples.REQUEST)))
  @ApiResponse(
      responseCode = "201",
      description = "새 저장 또는 같은 clientRecordId의 기존 기록",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ManualNursingRecordResponse.class),
              examples = @ExampleObject(value = ManualNursingRecordApiExamples.RESPONSE)))
  @ApiResponse(responseCode = "400", description = "요청·필드·Focus·길이 오류 또는 EMR 검증 거절")
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "PATIENT_NOT_FOUND")
  @ApiResponse(responseCode = "409", description = "clientRecordId가 다른 환자 기록에 사용됨")
  @ApiResponse(responseCode = "503", description = "EMR 전송 꺼짐·장애 또는 저장 결과 불명")
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ManualNursingRecordResponse create(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Valid @RequestBody ManualNursingRecordRequest request) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return service.create(nurse.staffId(), request);
  }
}
