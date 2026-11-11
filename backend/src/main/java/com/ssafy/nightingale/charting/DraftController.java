package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.DraftConfirmRequest;
import com.ssafy.nightingale.charting.dto.DraftConfirmResponse;
import com.ssafy.nightingale.charting.dto.DraftCopyCompleteResponse;
import com.ssafy.nightingale.charting.dto.DraftDiscardRequest;
import com.ssafy.nightingale.charting.dto.DraftDiscardResponse;
import com.ssafy.nightingale.charting.dto.DraftFieldsUpdateRequest;
import com.ssafy.nightingale.charting.dto.DraftHistoryResponse;
import com.ssafy.nightingale.charting.dto.DraftPatientAssignRequest;
import com.ssafy.nightingale.charting.dto.DraftResendResponse;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse;
import com.ssafy.nightingale.charting.dto.DraftSummaryResponse;
import com.ssafy.nightingale.charting.dto.DraftUpdateResponse;
import com.ssafy.nightingale.charting.send.DraftResendService;
import com.ssafy.nightingale.charting.service.DraftConfirmService;
import com.ssafy.nightingale.charting.service.DraftCopyService;
import com.ssafy.nightingale.charting.service.DraftDiscardService;
import com.ssafy.nightingale.charting.service.DraftQueryService;
import com.ssafy.nightingale.charting.service.DraftService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 간호사(NURSE)의 초안 검토: 환자별 목록, 원문·근거 조회, 확정 전 환자·필드 수정 */
@Tag(name = "차팅", description = "CHT 구술 접수와 초안 검토")
@RestController
@RequestMapping("/api/drafts")
@RequiredArgsConstructor
public class DraftController {

  private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

  private final DraftService draftService;
  private final DraftQueryService draftQueryService;
  private final DraftConfirmService draftConfirmService;
  private final DraftCopyService draftCopyService;
  private final DraftResendService draftResendService;
  private final DraftDiscardService draftDiscardService;

  @Operation(
      summary = "환자별 차팅 초안 목록",
      description =
          "권한: NURSE(다른 역할은 403). 현재 지정 환자 기준이며 수동 교정한 초안은 바뀐 환자 목록에 나온다. "
              + "SENT·COPIED를 제외한 DRAFT·CONFIRMED·SENDING·SEND_FAILED·SEND_UNKNOWN을 포함하고 환자 미지정 초안은 뺀다. "
              + "date 는 구술 시각을 Asia/Seoul 로 바꾼 날짜이고 생략하면 오늘. 정렬은 구술 시각 최신순. "
              + "항목에는 필드 현재 값만 있고 발화·근거·음성은 상세 조회로 본다. 없는 환자는 빈 목록. "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              array = @ArraySchema(schema = @Schema(implementation = DraftSummaryResponse.class)),
              examples = @ExampleObject(value = DraftApiExamples.PATIENT_LIST)))
  @ApiResponse(
      responseCode = "400",
      description = "emrPatientId 없음, date 형식 오류",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.INVALID_LIST_QUERY)))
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
  @GetMapping
  public List<DraftSummaryResponse> listByPatient(
      @Parameter(description = "EMR 환자 ID", example = "P-0001", required = true)
          @RequestParam(required = false)
          String emrPatientId,
      @Parameter(description = "YYYY-MM-DD(Asia/Seoul). 생략하면 오늘", example = "2026-11-05")
          @RequestParam(required = false)
          String date) {
    // 누락·형식 오류는 Spring 기본 예외가 500 으로 떨어지므로 직접 검사해 400
    if (emrPatientId == null || emrPatientId.isBlank()) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of("emrPatientId", "필수 값"));
    }
    return draftQueryService.findByPatient(emrPatientId.trim(), parseDate(date));
  }

  @Operation(
      summary = "차팅 이력 목록",
      description =
          "권한: NURSE(다른 역할은 403). 확정·전송·복사까지 포함한 읽기 전용 목록. "
              + "emrPatientId(환자별)·mine=true(내가 녹음한 것) 중 하나 이상 필수, 둘 다 주면 AND. "
              + "환자별은 현재 지정 환자 기준이고 환자 미정은 빼며, mine 만이면 환자 미정도 포함. "
              + "from·to 는 구술 시각을 Asia/Seoul 로 바꾼 날짜(양끝 포함). 생략하면 오늘 포함 최근 7일, 최대 31일. "
              + "정렬은 구술 시각 최신순. size 기본 50·최대 100, 다음 페이지는 응답 nextCursor 를 cursor 로 보낸다. "
              + "cursor 를 보내면 첫 페이지의 기간을 그대로 쓰고 from·to 는 무시한다(응답 from·to 로 확인). "
              + "emrPatientId·mine 은 첫 페이지와 같아야 하며 다르면 400. "
              + "항목에는 간호사 작성본 현재 값과 음성 정보만 있고 발화·근거·AI 참고본은 상세 조회로 본다. "
              + "재생은 audio.audioAssetId 로 재생 URL 을 따로 받는다. "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(responseCode = "200", description = "이력 한 페이지")
  @ApiResponse(
      responseCode = "400",
      description = "조건 없음, 날짜·기간·size·cursor 형식 오류",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = @ExampleObject(value = DraftApiExamples.INVALID_LIST_QUERY)))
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
  @GetMapping("/history")
  public DraftHistoryResponse history(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Parameter(description = "EMR 환자 ID", example = "P-0001") @RequestParam(required = false)
          String emrPatientId,
      @Parameter(description = "true 면 로그인한 간호사가 녹음한 것만") @RequestParam(required = false)
          String mine,
      @Parameter(description = "시작 날짜 YYYY-MM-DD(Asia/Seoul)", example = "2026-11-03")
          @RequestParam(required = false)
          String from,
      @Parameter(description = "끝 날짜 YYYY-MM-DD(Asia/Seoul). 생략하면 오늘", example = "2026-11-09")
          @RequestParam(required = false)
          String to,
      @Parameter(description = "이전 응답의 nextCursor. 첫 페이지는 생략") @RequestParam(required = false)
          String cursor,
      @Parameter(description = "1~100. 생략하면 50") @RequestParam(required = false) String size) {
    // - 형식 오류를 Spring 기본 변환에 맡기면 500 이 될 수 있어 문자열로 받아 직접 검사
    String patient = emrPatientId == null || emrPatientId.isBlank() ? null : emrPatientId.trim();
    String staffId = null;
    if (parseFlag("mine", mine)) {
      if (nurse == null) {
        throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
      }
      staffId = nurse.staffId();
    }
    LocalDate toDate = parseOptionalDate("to", to);
    LocalDate fromDate = parseOptionalDate("from", from);
    if (toDate == null) {
      toDate = LocalDate.now(DraftQueryService.HOSPITAL_ZONE);
    }
    if (fromDate == null) {
      fromDate = toDate.minusDays(DraftQueryService.HISTORY_DEFAULT_DAYS - 1);
    }
    return draftQueryService.findHistory(
        patient,
        staffId,
        fromDate,
        toDate,
        cursor == null || cursor.isBlank() ? null : cursor.trim(),
        parseSize(size));
  }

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

  @Operation(
      summary = "차팅 초안 필드 수정",
      description = "Focus는 40자, 나머지 필드는 1000자까지 입력할 수 있다.",
      security = @SecurityRequirement(name = "bearer"))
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

  @Operation(
      summary = "차팅 초안 확정",
      description =
          "권한: NURSE. DRAFT·현재 버전·환자 지정·필수 필드를 검사하고 확정한다. "
              + "확정자는 로그인 간호사(토큰). "
              + "FALL_FOLLOWUP이면 연결된 낙상 경보를 FALL 로 함께 닫는다(경보 확인자는 구술한 간호사).",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(implementation = DraftConfirmResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.CONFIRMED)))
  @ApiResponse(responseCode = "400", description = "Focus 등 필수 필드 누락")
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "초안 또는 경보 없음")
  @ApiResponse(responseCode = "409", description = "버전·상태·환자·경보 조건 충돌")
  @PostMapping("/{draftId}/confirm")
  public DraftConfirmResponse confirm(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID draftId,
      @Valid @RequestBody DraftConfirmRequest request) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return draftConfirmService.confirm(draftId, request.version(), nurse.staffId());
  }

  @Operation(
      summary = "확정 전 차팅 초안 폐기",
      description =
          "권한: NURSE. DRAFT 초안을 폐기한다(라운딩·낙상 후속 기록 모두). 연결 경보는 바꾸지 않는다. "
              + "오경보는 경보 현장 확인 API 에 NOT_FALL 을 보낸 뒤 폐기한다. "
              + "초안·STT·접수는 삭제하고 음성 자산 감사 행은 남긴다. "
              + "RustFS 객체는 커밋 뒤 비동기로 삭제하며 실패하면 회수 스케줄러가 재시도한다. "
              + "이미 폐기된 초안의 재호출은 404이며 앱은 삭제 완료로 처리한다.",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = DraftDiscardResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.DISCARDED)))
  @ApiResponse(responseCode = "400", description = "version 누락·음수")
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "초안 없음·이미 폐기됨")
  @ApiResponse(responseCode = "409", description = "DRAFT 아님·버전 충돌")
  @PostMapping("/{draftId}/discard")
  public DraftDiscardResponse discard(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID draftId,
      @Valid @RequestBody DraftDiscardRequest request) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return draftDiscardService.discard(draftId, request.version(), nurse.staffId());
  }

  @Operation(
      summary = "차팅 초안 복사 완료",
      description = "권한: NURSE. SEND_FAILED 상태에서만 COPIED로 기록하며 재호출은 멱등이다.",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(implementation = DraftCopyCompleteResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.COPIED)))
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "초안 없음")
  @ApiResponse(responseCode = "409", description = "전송 완료 또는 복사 불가 상태")
  @PostMapping("/{draftId}/copied")
  public DraftCopyCompleteResponse copied(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID draftId) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return draftCopyService.copied(draftId, nurse.staffId());
  }

  @Operation(
      summary = "차팅 초안 EMR 다시 보내기",
      description =
          "권한: NURSE. 저장 여부를 모르는 SEND_UNKNOWN 초안을 같은 externalId 로 한 번 더 보낸다. "
              + "EMR 에 이미 있으면 그 기록으로 SENT 가 되고 없으면 새로 저장되므로 중복이 생기지 않는다. "
              + "요청만 받고 202 로 바로 돌아오며, 결과는 초안 조회의 status(SENDING → SENT 또는 SEND_UNKNOWN)로 본다. "
              + "대기 중인 요청이 있으면 새로 만들지 않고 그 요청을 돌려준다. SEND_FAILED 는 수동 복사 대상이라 받지 않는다.",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(
      responseCode = "202",
      content =
          @Content(
              schema = @Schema(implementation = DraftResendResponse.class),
              examples = @ExampleObject(value = DraftApiExamples.RESEND_REQUESTED)))
  @ApiResponse(responseCode = "401", description = "토큰 없음·만료")
  @ApiResponse(responseCode = "403", description = "NURSE가 아님")
  @ApiResponse(responseCode = "404", description = "초안 없음")
  @ApiResponse(
      responseCode = "409",
      description =
          "이미 전송됨(CHARTING_DRAFT_ALREADY_SENT), 보내는 중(CHARTING_DRAFT_SENDING), "
              + "그 밖의 상태(CHARTING_DRAFT_NOT_RESENDABLE)")
  @ApiResponse(responseCode = "503", description = "EMR 자동 전송 꺼짐(CHARTING_DRAFT_SEND_DISABLED)")
  @PostMapping("/{draftId}/resend")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public DraftResendResponse resend(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID draftId) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return draftResendService.request(draftId, nurse.staffId());
  }

  /** 생략: 병원 시간대 오늘 / 형식 오류: 400 */
  private static LocalDate parseOptionalDate(String name, String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(raw.trim());
    } catch (DateTimeParseException e) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of(name, raw));
    }
  }

  /** true·false 만 허용. 생략하면 false */
  private static boolean parseFlag(String name, String raw) {
    if (raw == null || raw.isBlank()) {
      return false;
    }
    return switch (raw.trim().toLowerCase(Locale.ROOT)) {
      case "true" -> true;
      case "false" -> false;
      default -> throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of(name, raw));
    };
  }

  /** 생략하면 기본값. 범위 검사는 서비스 */
  private static int parseSize(String raw) {
    if (raw == null || raw.isBlank()) {
      return DraftQueryService.HISTORY_DEFAULT_SIZE;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException e) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of("size", raw));
    }
  }

  private static LocalDate parseDate(String raw) {
    if (raw == null || raw.isBlank()) {
      return LocalDate.now(DraftQueryService.HOSPITAL_ZONE);
    }
    try {
      return LocalDate.parse(raw.trim());
    } catch (DateTimeParseException e) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, Map.of("date", raw));
    }
  }
}
