package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.EmrNursingRecordResponse;
import com.ssafy.nightingale.charting.service.EmrNursingRecordQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 환자의 EMR 간호기록 목록. 대시보드에서 환자를 눌러 지난 기록을 볼 때 부른다. */
@Tag(name = "차팅", description = "CHT 구술 접수와 초안 검토")
@RestController
@RequiredArgsConstructor
public class EmrNursingRecordController {

  private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

  private final EmrNursingRecordQueryService emrNursingRecordQueryService;

  @Operation(
      summary = "환자 EMR 간호기록 목록",
      description =
          "EMR 에 저장된 이 환자의 간호기록. 간호 일시 최신순. 요청마다 EMR 에서 읽고 서버에 저장하지 않는다. "
              + "병동에서 EMR 에 직접 쓴 기록(source 가 NIGHTINGALE 이 아님)과 우리가 보낸 기록(source NIGHTINGALE: 확정 초안 자동 전송, "
              + "간호기록 직접 작성)이 함께 나온다. 차팅 이력(GET /api/drafts/history)은 우리 초안 목록이라 NIGHTINGALE 기록과 겹친다. "
              + "칸에는 양식 표시 이름(label), 작성자에는 환자 병동 직원 명단의 이름(authorName, 모르면 null)을 붙인다. "
              + "오류: 401 COMMON_UNAUTHORIZED, 404 PATIENT_NOT_FOUND, 503 EMR_UNAVAILABLE(EMR 이 응답하지 않을 때)",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              array =
                  @ArraySchema(schema = @Schema(implementation = EmrNursingRecordResponse.class)),
              examples = @ExampleObject(value = EmrNursingRecordApiExamples.LIST)))
  @ApiResponse(
      responseCode = "401",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = EmrNursingRecordApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = EmrNursingRecordApiExamples.NOT_FOUND)))
  @ApiResponse(
      responseCode = "503",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = EmrNursingRecordApiExamples.EMR_UNAVAILABLE)))
  @GetMapping("/api/patients/{emrPatientId}/nursing-records")
  public List<EmrNursingRecordResponse> list(
      @Parameter(example = "P-0003") @PathVariable String emrPatientId) {
    return emrNursingRecordQueryService.list(emrPatientId);
  }
}
