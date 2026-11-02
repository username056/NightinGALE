package com.ssafy.nightingale.patient.controller;

import com.ssafy.nightingale.patient.dto.PatientLinkRequest;
import com.ssafy.nightingale.patient.dto.PatientLinkResponse;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "환자–태그 연결", description = "EMR 환자를 환자 태그에 연결·해제. 환자 정보는 저장하지 않고 연결 이력만 남긴다")
@RestController
@RequestMapping("/api/devices/{deviceId}/patient-link")
@RequiredArgsConstructor
public class PatientLinkController {

  private final PatientLinkService patientLinkService;

  @Operation(
      summary = "태그에 환자 연결",
      description =
          "이미 같은 환자에 연결돼 있으면 그 연결을 그대로 준다. 다른 환자에 연결된 태그는 먼저 해제해야 한다. "
              + "연결되면 태그 병동으로 patient.changed(reason TAG_LINKED)를 보낸다. "
              + "오류: 400 COMMON_INVALID_REQUEST·PATIENT_LINK_NOT_PATIENT_TAG, 404 DEVICE_NOT_FOUND, "
              + "409 PATIENT_LINK_TAG_IN_USE")
  @PutMapping
  public PatientLinkResponse link(
      @PathVariable String deviceId, @Valid @RequestBody PatientLinkRequest request) {
    return patientLinkService.link(deviceId, request.emrPatientId());
  }

  @Operation(
      summary = "태그의 환자 연결 해제",
      description =
          "이력은 남긴다. 연결이 없어도 204. 해제되면 patient.changed(reason TAG_UNLINKED)를 보낸다. "
              + "오류: 404 DEVICE_NOT_FOUND")
  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void unlink(@PathVariable String deviceId) {
    patientLinkService.unlink(deviceId);
  }
}
