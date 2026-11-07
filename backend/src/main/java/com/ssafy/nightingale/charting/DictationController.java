package com.ssafy.nightingale.charting;

import com.ssafy.nightingale.charting.dto.DictationResolveRequest;
import com.ssafy.nightingale.charting.service.DraftService;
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

/** 웹 미처리 목록의 환자 미정 구술(dictation = 접수 capture)에서 환자 선택(S15P31C101-593) */
@Tag(name = "차팅", description = "CHT 구술 접수와 초안 검토")
@RestController
@RequestMapping("/api/dictations")
@RequiredArgsConstructor
public class DictationController {

  private final DraftService draftService;

  @Operation(
      summary = "환자 미정 구술의 환자 선택",
      description =
          "권한: NURSE. 미처리 목록 binding_needed 의 dictationId(=captureId)로 부른다. 그 접수의 환자 미정 초안에 환자를 지정하고 "
              + "charting.draft.ready 를 보낸다. 웹은 미처리 목록을 다시 불러 같은 초안을 draft_review 로 받는다. "
              + "환자 지정 규칙은 PATCH /api/drafts/{draftId}/patient 와 같다(병동·입원 여부 제한 없음). "
              + "오류: 400 COMMON_INVALID_REQUEST, 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, "
              + "404 CHARTING_DRAFT_NOT_FOUND(초안 생성 전·없는 접수)·PATIENT_NOT_FOUND, "
              + "409 CHARTING_DICTATION_ALREADY_RESOLVED·CHARTING_DRAFT_VERSION_CONFLICT(동시 선택), 503 EMR_UNAVAILABLE",
      security = @SecurityRequirement(name = "bearer"))
  @ApiResponse(responseCode = "202", description = "지정 완료. 본문 없음")
  @PostMapping("/{captureId}/resolve")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public void resolve(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable UUID captureId,
      @Valid @RequestBody DictationResolveRequest request) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    draftService.resolveDictation(captureId, request.emrPatientId().trim());
  }
}
