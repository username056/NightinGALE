package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.DraftFieldsUpdateRequest;
import com.ssafy.nightingale.charting.dto.DraftPatientAssignRequest;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse;
import com.ssafy.nightingale.charting.dto.DraftUpdateResponse;
import com.ssafy.nightingale.charting.service.DraftService;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 간호사(NURSE)의 초안 검토: 원문·근거 조회, 확정 전 환자·필드 수정 */
@Tag(name = "차팅", description = "CHT 구술 접수와 초안 검토")
@RestController
@RequestMapping("/api/drafts")
@RequiredArgsConstructor
public class DraftController {

  private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

  private final DraftService draftService;

  @Operation(summary = "차팅 초안 검토 조회", security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      description = "환자 매칭·음성·발화·필드·근거 조회",
      content =
          @Content(
              schema = @Schema(implementation = DraftReviewResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.REVIEW)))
  @ApiResponse(
      responseCode = "401",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "403",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.FORBIDDEN)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.NOT_FOUND)))
  @GetMapping("/{draftId}")
  public DraftReviewResponse review(@PathVariable UUID draftId) {
    return draftService.review(draftId);
  }

  @Operation(summary = "차팅 초안 환자 수동 교정", security = @SecurityRequirement(name = "bearer"))
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      required = true,
      content = @Content(examples = @ExampleObject(value = DraftApiExamples.PATIENT_REQUEST)))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(implementation = DraftUpdateResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.UPDATED)))
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(value = "{\"code\":\"COMMON_INVALID_REQUEST\",\"status\":400}")))
  @ApiResponse(
      responseCode = "401",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "403",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.FORBIDDEN)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.NOT_FOUND)))
  @ApiResponse(
      responseCode = "409",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.CONFLICT)))
  @ApiResponse(
      responseCode = "503",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.EMR_UNAVAILABLE)))
  @PatchMapping("/{draftId}/patient")
  public DraftUpdateResponse assignPatient(
      @PathVariable UUID draftId, @Valid @RequestBody DraftPatientAssignRequest request) {
    return draftService.assignPatient(draftId, request);
  }

  @Operation(summary = "차팅 초안 필드 수정", security = @SecurityRequirement(name = "bearer"))
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      required = true,
      content = @Content(examples = @ExampleObject(value = DraftApiExamples.FIELDS_REQUEST)))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(implementation = DraftUpdateResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.UPDATED)))
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.INVALID_FIELD)))
  @ApiResponse(
      responseCode = "401",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "403",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.FORBIDDEN)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.NOT_FOUND)))
  @ApiResponse(
      responseCode = "409",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.CONFLICT)))
  @PatchMapping("/{draftId}/fields")
  public DraftUpdateResponse updateFields(
      @PathVariable UUID draftId, @Valid @RequestBody DraftFieldsUpdateRequest request) {
    return draftService.updateFields(draftId, request);
  }
}
