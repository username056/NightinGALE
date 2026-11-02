package com.ssafy.nightingale.mockemr.patient.controller;

import com.ssafy.nightingale.mockemr.patient.dto.PatientResponse;
import com.ssafy.nightingale.mockemr.patient.dto.PatientUpdateRequest;
import com.ssafy.nightingale.mockemr.patient.service.PatientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "환자", description = "입원 환자 명단, 환자 정보, 환자 수정")
@RestController
@RequestMapping("/api/patients")
public class PatientController {

  private final PatientService patientService;

  public PatientController(PatientService patientService) {
    this.patientService = patientService;
  }

  @Operation(
      summary = "입원 환자 명단 (MEMR-02)",
      description = "입원 중인 환자만, 병실·침상 순. 모르는 병동이면 빈 배열. wardId 가 없거나 비었으면 400")
  @GetMapping
  public List<PatientResponse> list(
      @Parameter(example = "ward-3") @RequestParam @NotBlank(message = "wardId 를 입력하세요.")
          String wardId) {
    return patientService.listAdmitted(wardId);
  }

  @Operation(summary = "환자 한 명 (MEMR-03)", description = "퇴원 환자도 준다. 없으면 404 PATIENT_NOT_FOUND")
  @GetMapping("/{emrPatientId}")
  public PatientResponse get(@Parameter(example = "P-0003") @PathVariable String emrPatientId) {
    return patientService.get(emrPatientId);
  }

  @Operation(
      summary = "환자 수정 (MEMR-04)",
      description =
          "병실·침상·낙상 고위험·입원 상태 중 보낸 값만 바꾼다. 실제로 바뀐 값이 있을 때만 updatedAt 이 바뀐다. "
              + "바꿀 값이 없으면 400, 없는 환자면 404 PATIENT_NOT_FOUND")
  @PatchMapping("/{emrPatientId}")
  public PatientResponse update(
      @Parameter(example = "P-0003") @PathVariable String emrPatientId,
      @Valid @RequestBody PatientUpdateRequest request) {
    return patientService.update(emrPatientId, request);
  }
}
