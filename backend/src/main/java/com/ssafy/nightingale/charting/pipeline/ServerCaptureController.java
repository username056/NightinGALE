package com.ssafy.nightingale.charting.pipeline;

import com.ssafy.nightingale.charting.dto.ServerCaptureJobResponse;
import com.ssafy.nightingale.charting.dto.ServerCaptureRequest;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 서버 처리 접수(B). 기존 /api/captures 는 그대로 두고 옆에 둔다. 앱 설정으로 고른다 */
@Tag(name = "차팅", description = "CHT 구술 접수")
@RestController
@RequestMapping("/api/captures/server-jobs")
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class ServerCaptureController {

  private final ServerCaptureService service;

  @Operation(
      summary = "CHT-01 서버 처리 접수(B)",
      description =
          "권한: NURSE. READY 본인 음성과 기기 화자 분리 구간을 받아 서버가 STT·화자 붙이기·역할 배정 뒤 /api/captures 와 같은 규칙으로 접수한다. "
              + "바로 작업 ID 를 돌려준다(202). GET 으로 상태를 묻고 ACCEPTED 면 captureId 로 초안을 기다린다. "
              + "같은 clientCaptureId 로 다시 보내면 같은 작업(실패한 작업만 새로)")
  @SecurityRequirement(name = "bearer")
  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public ServerCaptureJobResponse submit(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @Valid @RequestBody ServerCaptureRequest request) {
    return service.submit(staffIdOf(nurse), nurse.wardId(), request);
  }

  @Operation(
      summary = "CHT-01 서버 처리 접수 상태",
      description =
          "권한: NURSE(본인 작업만). 오류: 404 CHARTING_SERVER_JOB_NOT_FOUND(없거나 서버 재시작으로 사라짐. 같은 요청을 다시 보낸다)")
  @SecurityRequirement(name = "bearer")
  @GetMapping("/{jobId}")
  public ServerCaptureJobResponse get(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse, @PathVariable UUID jobId) {
    return service.get(staffIdOf(nurse), jobId);
  }

  private static String staffIdOf(NurseRef nurse) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    return nurse.staffId();
  }
}
