package com.ssafy.nightingale.device.controller;

import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.dto.DeviceResponse;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.ward.service.WardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "장치", description = "환자 태그·앵커·간호사 폰 등록과 목록, 연결 상태(DEV-01~03)")
@RestController
@RequiredArgsConstructor
public class DeviceController {

  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;
  private final WardService wardService;

  @Operation(
      summary = "장치 등록",
      description =
          "배터리·마지막 수신은 비워 두고 장치가 데이터를 보내면 채운다. "
              + "오류: 400 COMMON_INVALID_REQUEST, 404 WARD_NOT_FOUND, 409 DEVICE_DUPLICATED")
  @PostMapping("/api/devices")
  @ResponseStatus(HttpStatus.CREATED)
  public DeviceResponse register(@Valid @RequestBody DeviceRegisterRequest request) {
    Device device = deviceService.register(request);
    return DeviceResponse.of(device, request.wardId(), null, Instant.now());
  }

  @Operation(summary = "장치 한 대", description = "오류: 404 DEVICE_NOT_FOUND")
  @GetMapping("/api/devices/{deviceId}")
  public DeviceResponse get(@PathVariable String deviceId) {
    Device device = deviceService.get(deviceId);
    String wardCode = wardService.codeOf(device.getWardId()).orElse(null);
    String patient =
        patientLinkService.currentPatients(List.of(device.getId())).get(device.getId());
    return DeviceResponse.of(device, wardCode, patient, Instant.now());
  }

  @Operation(
      summary = "병동 장치 목록 (API-08)",
      description = "태그 ID ↔ UWB 주소 대응표, 태그의 환자, 폰의 직원, 연결 상태. 오류: 404 WARD_NOT_FOUND")
  @GetMapping("/api/wards/{wardId}/devices")
  public List<DeviceResponse> list(
      @PathVariable String wardId,
      @Parameter(description = "이 종류만. patient_tag / nurse_phone / anchor / mmwave")
          @RequestParam(required = false)
          String kind) {
    List<Device> devices = deviceService.listByWard(wardId, kind);
    Map<UUID, String> patients =
        patientLinkService.currentPatients(devices.stream().map(Device::getId).toList());
    Instant now = Instant.now();
    return devices.stream()
        .map(device -> DeviceResponse.of(device, wardId, patients.get(device.getId()), now))
        .toList();
  }
}
