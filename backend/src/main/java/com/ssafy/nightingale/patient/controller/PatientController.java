package com.ssafy.nightingale.patient.controller;

import com.ssafy.nightingale.patient.dto.PatientDetailResponse;
import com.ssafy.nightingale.patient.service.PatientQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "환자", description = "EMR 환자 정보 조회(EMR-02). 명단은 Mock EMR 에서 읽어 메모리에만 둔다")
@RestController
@RequestMapping("/api/patients")
@RequiredArgsConstructor
public class PatientController {

  private final PatientQueryService patientQueryService;

  @Operation(
      summary = "환자 한 명 (API-07)",
      description =
          "EMR 정보 + 지금 단 태그 + 감시 상태(POS-07, 첫 판단 전이면 null). position 은 지금 연결된 태그의 마지막 위치(position.updated 와 같은 값, zoneName 은 도면 구역 이름, source 는 AUTO·REPLAY). 태그가 없거나 서버가 뜬 뒤 위치를 받은 적이 없으면 null. "
              + "EMR 이 응답하지 않으면 마지막 명단으로 답하고 emrStale=true. "
              + "오류: 401 COMMON_UNAUTHORIZED, 404 PATIENT_NOT_FOUND, 503 EMR_UNAVAILABLE(마지막 명단에도 없을 때)")
  @SecurityRequirement(name = "bearer")
  @GetMapping("/{emrPatientId}")
  public PatientDetailResponse get(
      @Parameter(example = "P-0003") @PathVariable String emrPatientId) {
    return patientQueryService.get(emrPatientId);
  }
}
