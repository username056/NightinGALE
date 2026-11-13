package com.ssafy.nightingale.route;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.route.RouteRepository.JudgedTrip;
import com.ssafy.nightingale.route.dto.RouteLabelRequest;
import com.ssafy.nightingale.route.dto.RouteListResponse;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 환자의 이동과 경로 판정 조회·평가(웹 환자 화면). 결과는 경보가 아니라 창으로 본다. */
@Tag(name = "이상행동", description = "보행 속도·활동 범위의 하루 지표와 판정(S15P31C101-453)")
@RestController
@RequestMapping("/api/patients/{emrPatientId}/routes")
@RequiredArgsConstructor
public class RouteController {

  static final int MAX_DAYS = 14;
  static final int MAX_TRIPS = 300;

  private final RouteRepository repository;
  private final RouteLayouts layouts;
  private final RouteProperties props;
  private final EmrPatientService emrPatientService;

  @Operation(
      summary = "환자 이동·경로 판정 조회",
      description =
          "권한: NURSE. 지금부터 days 일(기본 1, 최대 14) 안에 출발한 이동과 판정을 최근 순으로 돌려준다(최대 300건). "
              + "status 가 different 인 것이 \"평소 경로와 다름\"이고 문헌 기준 판정이 아닌 AI 추정이다. "
              + "onlyDifferent=true 면 그것만. "
              + "오류: 400 COMMON_INVALID_REQUEST(days 범위), 401, 404 PATIENT_NOT_FOUND(없거나 다른 병동 환자)",
      security = @SecurityRequirement(name = "bearer"))
  @GetMapping
  public RouteListResponse list(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String emrPatientId,
      @RequestParam(defaultValue = "1") int days,
      @RequestParam(defaultValue = "false") boolean onlyDifferent) {
    requirePatient(nurse, emrPatientId);
    if (days < 1 || days > MAX_DAYS) {
      throw new BusinessException(
          ErrorCode.COMMON_INVALID_REQUEST, "days 는 1~" + MAX_DAYS + " 이어야 합니다.");
    }
    Instant to = Instant.now();
    Instant from = to.minus(Duration.ofDays(days));
    List<RouteListResponse.Item> trips =
        repository.findByPatient(emrPatientId, from, to, onlyDifferent, MAX_TRIPS).stream()
            .map(RouteListResponse.Item::of)
            .toList();
    return new RouteListResponse(emrPatientId, from, to, trips);
  }

  @Operation(
      summary = "이동 한 번의 지도 그림",
      description =
          "권한: NURSE. 병동 지도 위에 평소 이동(회색)과 이 이동(빨간색)을 그린 PNG. GMS 에 보낸 그림과 같은 방식으로 그린다. "
              + "오류: 400 COMMON_INVALID_REQUEST(그 환자의 이동이 아니거나 병동 배치가 없음), 401, 404 PATIENT_NOT_FOUND",
      security = @SecurityRequirement(name = "bearer"))
  @GetMapping(value = "/{tripId}/map", produces = MediaType.IMAGE_PNG_VALUE)
  public ResponseEntity<byte[]> map(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String emrPatientId,
      @PathVariable UUID tripId) {
    requirePatient(nurse, emrPatientId);
    Trip trip = requireTrip(emrPatientId, tripId).trip();
    LayoutDocument layout =
        layouts
            .forDevice(trip.deviceId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.COMMON_INVALID_REQUEST, "병동 배치가 없어 그릴 수 없습니다."));
    List<Trip> history =
        repository.findHistory(
            trip.deviceId(),
            trip.startedAt().minus(Duration.ofDays(props.historyDays())),
            trip.startedAt());
    byte[] png =
        RouteMapRenderer.render(layout, RouteJudgmentService.pastPaths(history), trip.path());
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .cacheControl(CacheControl.noStore())
        .body(png);
  }

  @Operation(
      summary = "경로 판정에 간호사 평가 남기기",
      description =
          "권한: NURSE. correct(맞음) / wrong(아님) / usual(원래 그렇게 다니는 환자)와 덧붙이는 말을 남긴다. "
              + "같은 환자의 다음 판정에 참고로 들어간다. 다시 보내면 덮어쓴다. "
              + "오류: 400 COMMON_INVALID_REQUEST(label 형식, 그 환자의 이동이 아님, 아직 판정 전), 401, 404 PATIENT_NOT_FOUND",
      security = @SecurityRequirement(name = "bearer"))
  @PostMapping("/{tripId}/label")
  public RouteListResponse.Item label(
      @Parameter(hidden = true) @AuthenticationPrincipal NurseRef nurse,
      @PathVariable String emrPatientId,
      @PathVariable UUID tripId,
      @Valid @RequestBody RouteLabelRequest request) {
    requirePatient(nurse, emrPatientId);
    requireTrip(emrPatientId, tripId);
    String note =
        request.note() == null || request.note().isBlank() ? null : request.note().strip();
    if (!repository.label(tripId, request.label(), note, nurse.staffId(), Instant.now())) {
      throw new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, "아직 판정되지 않은 이동입니다.");
    }
    return RouteListResponse.Item.of(requireTrip(emrPatientId, tripId));
  }

  private void requirePatient(NurseRef nurse, String emrPatientId) {
    if (nurse == null) {
      throw new BusinessException(ErrorCode.COMMON_UNAUTHORIZED);
    }
    EmrPatient patient =
        emrPatientService
            .find(emrPatientId)
            .orElseThrow(() -> new BusinessException(ErrorCode.PATIENT_NOT_FOUND));
    if (!Objects.equals(patient.wardId(), nurse.wardId())) {
      throw new BusinessException(ErrorCode.PATIENT_NOT_FOUND);
    }
  }

  /** 이동 전용 오류 코드는 공통 오류 목록(기존 파일)에 없어 400 과 설명으로 알린다 */
  private JudgedTrip requireTrip(String emrPatientId, UUID tripId) {
    return repository
        .findJudged(tripId)
        .filter(row -> emrPatientId.equals(row.trip().emrPatientId()))
        .orElseThrow(
            () -> new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, "이 환자의 이동이 아닙니다."));
  }
}
