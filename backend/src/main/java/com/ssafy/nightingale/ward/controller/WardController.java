package com.ssafy.nightingale.ward.controller;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import com.ssafy.nightingale.ward.dto.WardSnapshot;
import com.ssafy.nightingale.ward.dto.WardSummary;
import com.ssafy.nightingale.ward.service.LayoutService;
import com.ssafy.nightingale.ward.service.WardSnapshotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(
    name = "병동",
    description =
        "병동 목록, 스냅샷(API-04), 배치(지도 범위·구역·평면도·앵커 좌표 변환·침상·출입문·mmWave·관리자 설정값). "
            + "배치는 공통 도면 frontend/src/mocks/data/lab-layout.json 과 같은 구조다. "
            + "배치 등록·설정값 변경은 자기 병동 수간호사(HEAD_NURSE)만")
@RestController
@RequiredArgsConstructor
public class WardController {

  private final LayoutService layoutService;
  private final WardSnapshotService wardSnapshotService;

  @Operation(summary = "병동 목록", description = "병동 ID 순. 배치가 없는 병동은 configVersion 이 null")
  @GetMapping("/api/wards")
  public List<WardSummary> list() {
    return layoutService.wards();
  }

  @Operation(
      summary = "병동 스냅샷 (API-04)",
      description =
          "대시보드 초기 로드·재연결용 현재 상태. 배치·간호사·환자·위치·끝나지 않은 경보·장치·감시 상태와 seq. "
              + "목록 항목은 실시간 메시지 payload 와 같고, 웹은 seq 보다 큰 메시지부터 이어서 적용한다. "
              + "EMR 이 응답하지 않아도 200(간호사·환자 빈 목록, emrStale=true). 배치가 없으면 layout=null. "
              + "lastVisits 는 이 병동 간호사가 남긴 환자별 마지막 방문(열린 방문은 endedAt=null). "
              + "권한: 자기 병동 간호사(역할 무관, 미처리 목록·실시간 연결과 같은 규칙). "
              + "오류: 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 WARD_NOT_FOUND",
      security = @SecurityRequirement(name = "bearer"))
  @GetMapping("/api/wards/{wardId}/snapshot")
  public WardSnapshot snapshot(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String wardId) {
    requireOwnWard(nurse, wardId);
    return wardSnapshotService.snapshot(wardId);
  }

  @Operation(
      summary = "병동 환자 목록 (API-06)",
      description =
          "입원 환자 카드 목록. 스냅샷의 patients 와 같은 항목(EMR 명단 순, 병실 구역·침상 표시·지금 단 태그)이고, "
              + "웹이 patient.changed 를 받고 명단만 다시 부를 때 쓴다. 경보·감시 상태·위치는 스냅샷과 실시간 메시지로 받는다. "
              + "권한: 자기 병동 간호사(스냅샷과 같은 규칙). "
              + "오류: 401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 WARD_NOT_FOUND, "
              + "503 EMR_UNAVAILABLE(한 번도 못 읽은 병동인데 EMR 미응답. 읽은 적 있으면 마지막 명단으로 200)",
      security = @SecurityRequirement(name = "bearer"))
  @GetMapping("/api/wards/{wardId}/patients")
  public List<WardSnapshot.Patient> patients(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String wardId) {
    requireOwnWard(nurse, wardId);
    return wardSnapshotService.patients(wardId);
  }

  @Operation(
      summary = "병동 배치 조회",
      description =
          "지금 쓰는 배치. 구역은 등록한 순서. 파일로 저장하면 웹·위치 서버가 공통 도면으로 그대로 읽는다. "
              + "오류: 404 WARD_NOT_FOUND, 404 WARD_LAYOUT_NOT_FOUND")
  @GetMapping("/api/wards/{wardId}/layout")
  public LayoutDocument layout(@PathVariable String wardId) {
    return layoutService.active(wardId);
  }

  @Operation(
      summary = "병동 배치 등록",
      description =
          "새 configVersion 으로 저장하고 지금 쓰는 배치로 바꾼다. 이전 버전은 남는다. "
              + "위치 서버가 아직 공통 도면 파일을 읽으므로, 도면을 바꾸면 파일의 configVersion 을 올리고 그 파일을 그대로 올린다"
              + "(configVersion 필수, 서버가 짓지 않음). settings 에서 비운 값은 이전 배치 값을 쓴다. "
              + "_comment 외에 모르는 키는 400. 권한: 자기 병동 HEAD_NURSE. "
              + "오류: 400 COMMON_INVALID_REQUEST, 400 WARD_LAYOUT_INVALID(details 에 이유 목록), "
              + "401 COMMON_UNAUTHORIZED, 403 COMMON_FORBIDDEN, 404 WARD_NOT_FOUND, "
              + "409 WARD_LAYOUT_VERSION_DUPLICATED",
      security = @SecurityRequirement(name = "bearer"))
  @PutMapping("/api/wards/{wardId}/layout")
  public LayoutDocument register(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String wardId,
      @Valid @RequestBody LayoutDocument request) {
    requireOwnWard(nurse, wardId);
    return layoutService.register(wardId, request);
  }

  @Operation(
      summary = "관리자 설정값 변경",
      description =
          "침상 반경·출입문 접근 반경·야간 시간대. 보낸 값만 바꾸고 새 configVersion(<도면 버전>-s<번호>)을 만든다. "
              + "도면은 그대로라 위치가 싣는 도면 버전 행도 남아 있다. 야간 시작과 끝은 달라야 한다. 권한: 자기 병동 HEAD_NURSE. "
              + "오류: 400 COMMON_INVALID_REQUEST, 400 WARD_LAYOUT_INVALID, 401 COMMON_UNAUTHORIZED, "
              + "403 COMMON_FORBIDDEN, 404 WARD_NOT_FOUND, 404 WARD_LAYOUT_NOT_FOUND",
      security = @SecurityRequirement(name = "bearer"))
  @PatchMapping("/api/wards/{wardId}/layout/settings")
  public LayoutDocument updateSettings(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String wardId,
      @Valid @RequestBody LayoutSettings request) {
    requireOwnWard(nurse, wardId);
    return layoutService.updateSettings(wardId, request);
  }

  /** 역할(HEAD_NURSE)은 보안 설정이 먼저 본다. 여기서는 토큰의 병동과 같은지만 본다(미처리 목록·실시간 연결과 같은 규칙) */
  private static void requireOwnWard(NurseRef nurse, String wardId) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    if (!wardId.equals(nurse.wardId())) {
      throw new BusinessException(ErrorCode.COMMON_FORBIDDEN);
    }
  }
}
