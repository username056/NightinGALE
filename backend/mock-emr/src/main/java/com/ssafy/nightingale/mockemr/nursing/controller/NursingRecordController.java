package com.ssafy.nightingale.mockemr.nursing.controller;

import com.ssafy.nightingale.mockemr.common.config.OpenApiConfig;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordRequest;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordResponse;
import com.ssafy.nightingale.mockemr.nursing.dto.NursingRecordSavedResponse;
import com.ssafy.nightingale.mockemr.nursing.repository.NursingRecordRepository.Saved;
import com.ssafy.nightingale.mockemr.nursing.service.NursingRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "간호기록", description = "우리 서버가 확정한 간호기록 받기와 환자별 목록")
@RestController
@RequestMapping("/emr/nursing-records")
public class NursingRecordController {

  private final NursingRecordService nursingRecordService;

  public NursingRecordController(NursingRecordService nursingRecordService) {
    this.nursingRecordService = nursingRecordService;
  }

  @Operation(
      summary = "간호기록 저장 (MEMR-05)",
      description =
          "헤더 X-API-KEY 필요(없거나 틀리면 401 API_KEY_INVALID). 처음 받은 externalId 면 201, "
              + "같은 externalId 를 다시 받으면 저장하지 않고 200 + 처음 recordId. 없는 환자면 404 PATIENT_NOT_FOUND, "
              + "같은 externalId 가 다른 환자 기록에 이미 쓰였으면 409 EXTERNAL_ID_CONFLICT")
  @SecurityRequirement(name = OpenApiConfig.API_KEY_SCHEME)
  @PostMapping
  public ResponseEntity<NursingRecordSavedResponse> save(
      @Valid @RequestBody NursingRecordRequest request) {
    Saved saved = nursingRecordService.save(request);
    return ResponseEntity.status(saved.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(NursingRecordSavedResponse.from(saved.record()));
  }

  @Operation(
      summary = "환자별 간호기록 목록 (MEMR-06)",
      description = "간호 일시 최신순. 키는 필요 없다(Mock EMR 화면용). emrPatientId 가 없거나 비었으면 400, 없는 환자면 404")
  @GetMapping
  public List<NursingRecordResponse> list(
      @Parameter(example = "P-0003") @RequestParam @NotBlank(message = "emrPatientId 를 입력하세요.")
          String emrPatientId) {
    return nursingRecordService.listByPatient(emrPatientId);
  }
}
