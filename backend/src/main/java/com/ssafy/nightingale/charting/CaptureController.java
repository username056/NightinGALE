package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.dto.CaptureCreateResponse;
import com.ssafy.nightingale.charting.dto.CaptureDraftResponse;
import com.ssafy.nightingale.charting.service.CaptureProgressNotifier;
import com.ssafy.nightingale.charting.service.CaptureService;
import com.ssafy.nightingale.charting.service.DraftQueryService;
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
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * CHT-01 구술 접수(앱).
 *
 * <p>Capture·후보 태그·발화를 저장하고 접수 ID 만 돌려준다. 의료 사실·환자 언급 추출(#319), 환자 매칭(#322), 초안 생성(#320)은 {@code
 * CaptureAcceptedEvent} 를 시작 신호로 비동기 처리한다. 역할 검사(NURSE)는 {@code SecurityConfig} 가 본문 검증보다 먼저 한다.
 */
@Tag(name = "차팅", description = "CHT 구술 접수")
@RestController
@RequestMapping("/api/captures")
@RequiredArgsConstructor
public class CaptureController {

  private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

  private final CaptureService captureService;
  private final DraftQueryService draftQueryService;
  private final CaptureProgressNotifier progress;

  @Operation(
      summary = "CHT-01 구술 접수",
      description =
          "권한: NURSE(다른 역할은 403). 백엔드가 발급하고 업로드를 확인한(READY) 본인 음성 자산과 STT·화자 분리를 마친 시간순 발화를 받는다. "
              + "같은 clientCaptureId 를 다시 보내면 새로 만들지 않고 처음 접수 ID 를 202 로 돌려준다(본문이 달라도 처음 접수 기준). "
              + "candidateTagIds 는 가까운 순서이고 등록되지 않은 태그도 그대로 저장한다. "
              + "FALL_FOLLOWUP 은 낙상 경보에만 붙고, 경보당 하나다. 이미 후속 기록이 붙은 경보면 ROUNDING 으로 저장한다. "
              + "visitId 의 방문이 낙상에 대응한 방문(낙상 순간 곁에 있었거나 낙상 뒤 그 환자에게 처음 온 방문)이 아니면(visitId 없음 포함) ROUNDING 으로 저장한다. "
              + "환자 미확인 경보는 후보 태그에 경보 태그가 있어야 한다. "
              + "오류: 400 COMMON_INVALID_REQUEST·CHARTING_UTTERANCE_OUT_OF_AUDIO, 401 COMMON_UNAUTHORIZED, "
              + "403 COMMON_FORBIDDEN·CHARTING_AUDIO_NOT_OWNED, 404 CHARTING_AUDIO_NOT_FOUND·ALERT_NOT_FOUND, "
              + "409 CHARTING_AUDIO_NOT_READY·CHARTING_AUDIO_EXPIRED·CHARTING_AUDIO_DELETED·"
              + "CHARTING_AUDIO_ALREADY_USED·CHARTING_ALERT_NOT_FALL·"
              + "CHARTING_ALERT_NOT_FALL_TYPE·CHARTING_ALERT_TAG_MISMATCH")
  @SecurityRequirement(name = "bearer")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      required = true,
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = CaptureCreateRequest.class),
              examples =
                  @ExampleObject(
                      name = "rounding",
                      summary = "라운딩 구술",
                      value = CaptureApiExamples.REQUEST)))
  @ApiResponse(
      responseCode = "202",
      description = "접수됨(재전송이면 처음 접수 ID). 초안은 비동기로 만든다",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = CaptureCreateResponse.class),
              examples = @ExampleObject(name = "accepted", value = CaptureApiExamples.ACCEPTED)))
  @ApiResponse(
      responseCode = "400",
      description = "요청 값 오류, 양식과 alertId 조합 오류, 중복 태그, 음성 길이를 넘는 발화",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = {
                @ExampleObject(
                    name = "COMMON_INVALID_REQUEST",
                    value = CaptureApiExamples.INVALID_REQUEST),
                @ExampleObject(
                    name = "CHARTING_UTTERANCE_OUT_OF_AUDIO",
                    value = CaptureApiExamples.UTTERANCE_OUT_OF_AUDIO)
              }))
  @ApiResponse(
      responseCode = "401",
      description = "토큰 없음·만료",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      name = "COMMON_UNAUTHORIZED",
                      value = CaptureApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "403",
      description = "NURSE 가 아님, 다른 직원의 음성",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = {
                @ExampleObject(
                    name = "COMMON_FORBIDDEN",
                    value = CaptureApiExamples.FORBIDDEN_ROLE),
                @ExampleObject(
                    name = "CHARTING_AUDIO_NOT_OWNED",
                    value = CaptureApiExamples.AUDIO_NOT_OWNED)
              }))
  @ApiResponse(
      responseCode = "404",
      description = "음성 자산 또는 경보 없음",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = {
                @ExampleObject(
                    name = "CHARTING_AUDIO_NOT_FOUND",
                    value = CaptureApiExamples.AUDIO_NOT_FOUND),
                @ExampleObject(name = "ALERT_NOT_FOUND", value = CaptureApiExamples.ALERT_NOT_FOUND)
              }))
  @ApiResponse(
      responseCode = "409",
      description =
          "음성이 READY 가 아님, 초안 폐기로 삭제됨, 이미 다른 접수에 쓴 음성, 낙상 아님으로 확인된 경보, 낙상 경보가 아님,"
              + " 환자 미확인 경보의 태그가 후보에 없음",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples = {
                @ExampleObject(
                    name = "CHARTING_AUDIO_NOT_READY",
                    value = CaptureApiExamples.AUDIO_NOT_READY),
                @ExampleObject(
                    name = "CHARTING_AUDIO_EXPIRED",
                    value = CaptureApiExamples.AUDIO_EXPIRED),
                @ExampleObject(
                    name = "CHARTING_AUDIO_DELETED",
                    value = CaptureApiExamples.AUDIO_DELETED),
                @ExampleObject(
                    name = "CHARTING_AUDIO_ALREADY_USED",
                    value = CaptureApiExamples.AUDIO_ALREADY_USED),
                @ExampleObject(
                    name = "CHARTING_ALERT_NOT_FALL",
                    value = CaptureApiExamples.ALERT_NOT_FALL),
                @ExampleObject(
                    name = "CHARTING_ALERT_NOT_FALL_TYPE",
                    value = CaptureApiExamples.ALERT_NOT_FALL_TYPE),
                @ExampleObject(
                    name = "CHARTING_ALERT_TAG_MISMATCH",
                    value = CaptureApiExamples.ALERT_TAG_MISMATCH)
              }))
  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public CaptureCreateResponse create(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Valid @RequestBody CaptureCreateRequest request) {
    // SecurityConfig 가 NURSE 만 통과시키므로 오지 않는다. 설정이 빠졌을 때 500 대신 401
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    UUID captureId = captureService.accept(nurse.staffId(), nurse.wardId(), request);
    // 폰에서 처리한 접수(폰 STT·A). 서버 처리(B)는 ServerCaptureService 가 단계마다 따로 알린다
    progress.progress(
        nurse.wardId(), request.visitId(), CaptureProgressNotifier.DRAFTING, captureId, null);
    return new CaptureCreateResponse(captureId);
  }

  @Operation(
      summary = "접수로 차팅 초안 찾기",
      description =
          "권한: NURSE(다른 역할은 403). 초안은 접수 커밋 후 비동기로 만들어져 접수 응답에는 draftId 가 없다. "
              + "앱은 접수 후 이 경로를 짧은 간격으로 다시 불러 draftId 를 찾는다(약 1초 간격, 30초까지). "
              + "생성 전과 생성 실패는 구분하지 않고 둘 다 draftId=null. 환자 미지정(REVIEW_REQUIRED) 초안도 여기서 찾는다. "
              + "오류: 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 CHARTING_CAPTURE_NOT_FOUND")
  @SecurityRequirement(name = "bearer")
  @ApiResponse(
      responseCode = "200",
      description = "draftId 가 null 이면 아직 초안 없음",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = CaptureDraftResponse.class),
              examples = {
                @ExampleObject(name = "pending", value = CaptureApiExamples.DRAFT_PENDING),
                @ExampleObject(name = "found", value = CaptureApiExamples.DRAFT_FOUND)
              }))
  @ApiResponse(
      responseCode = "401",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      name = "COMMON_UNAUTHORIZED",
                      value = CaptureApiExamples.UNAUTHORIZED)))
  @ApiResponse(
      responseCode = "403",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      name = "COMMON_FORBIDDEN",
                      value = CaptureApiExamples.FORBIDDEN_ROLE)))
  @ApiResponse(
      responseCode = "404",
      content =
          @Content(
              mediaType = PROBLEM_JSON,
              examples =
                  @ExampleObject(
                      name = "CHARTING_CAPTURE_NOT_FOUND",
                      value = CaptureApiExamples.CAPTURE_NOT_FOUND)))
  @GetMapping("/{captureId}/draft")
  public CaptureDraftResponse draft(@PathVariable UUID captureId) {
    return draftQueryService.findByCapture(captureId);
  }
}
