package com.ssafy.nightingale.ward.service;

import com.ssafy.nightingale.charting.service.VisitService;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.dto.EmrRoster;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.emr.service.EmrStaffService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.pattern.service.PatternStates;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.MonitoringStates;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.safety.AlertQueryService;
import com.ssafy.nightingale.ward.domain.Ward;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.WardLayoutView;
import com.ssafy.nightingale.ward.dto.WardSnapshot;
import com.ssafy.nightingale.ward.repository.WardRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 병동 스냅샷(API-04). 대시보드가 처음 열리거나 실시간 연결이 끊겼다 다시 붙을 때 한 번 부른다. 각 도메인이 메모리·DB 에 둔 현재 상태를 모으기만 하고 새로
 * 저장하지 않는다.
 *
 * <p>EMR 이 응답하지 않아도 스냅샷은 돌려준다. 간호사·환자는 마지막으로 읽은 명단(없으면 빈 목록)이고, 환자 명단이 없거나 오래됐으면 {@code
 * emrStale=true}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WardSnapshotService {

  /** 스냅샷에 넣는 직원 역할. 초안 확정자를 고를 수 있는 사람 */
  private static final Set<String> NURSE_ROLES = Set.of("NURSE", "HEAD_NURSE");

  private final WardRepository wardRepository;
  private final RealtimePublisher realtimePublisher;
  private final LayoutService layoutService;
  private final EmrStaffService emrStaffService;
  private final EmrPatientService emrPatientService;
  private final DeviceService deviceService;
  private final PatientLinkService patientLinkService;
  private final LivePositions livePositions;
  private final MonitoringStates monitoringStates;
  private final PatternStates patternStates;
  private final AlertQueryService alertQueryService;
  private final VisitService visitService;

  /**
   * 병동의 지금 상태.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND
   */
  public WardSnapshot snapshot(String wardCode) {
    Ward ward =
        wardRepository
            .findByCode(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    // 다른 값보다 먼저 읽는다. 읽는 사이에 생긴 변경은 웹이 seq 뒤 메시지로 다시 받는다
    long seq = realtimePublisher.currentSeq(wardCode);
    Instant now = Instant.now();

    Optional<LayoutDocument> layout = layoutService.find(ward);
    Optional<EmrRoster> roster = roster(wardCode);
    return new WardSnapshot(
        ward.getCode(),
        ward.getName(),
        seq,
        layout.map(WardLayoutView::of).orElse(null),
        nurses(wardCode),
        roster.map(r -> patients(wardCode, r, layout)).orElse(List.of()),
        livePositions.byWard(wardCode),
        alertQueryService.activeInWard(wardCode),
        visitService.lastVisitsInWard(wardCode),
        deviceService.statuses(wardCode, now),
        monitoringStates.byWard(wardCode),
        patternStates.byWard(wardCode),
        roster.map(EmrRoster::stale).orElse(true),
        roster.map(EmrRoster::fetchedAt).orElse(null));
  }

  /**
   * 병동 입원 환자 카드 목록(API-06). 스냅샷의 {@code patients} 와 같은 값이다. 웹이 {@code patient.changed} 를 받고 명단만 다시
   * 부를 때 쓴다.
   *
   * <p>스냅샷과 달리 EMR 을 한 번도 읽지 못한 병동은 빈 목록 대신 503 으로 답한다. 명단만 묻는 요청은 빈 목록보다 원인이 보이는 쪽이 낫고, 웹은 그동안 스냅샷
   * 명단을 그대로 쓴다.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND, 아직 읽은 적 없는 병동인데 EMR 이 응답하지 않으면
   *     EMR_UNAVAILABLE
   */
  public List<WardSnapshot.Patient> patients(String wardCode) {
    Ward ward =
        wardRepository
            .findByCode(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    return patients(wardCode, emrPatientService.roster(wardCode), layoutService.find(ward));
  }

  /** 메모리에 둔 직원 명단을 쓴다. EMR 이 죽어 있어도 스냅샷마다 timeout 을 기다리지 않는다({@link EmrStaffService}) */
  private List<WardSnapshot.Nurse> nurses(String wardCode) {
    return emrStaffService.listByWard(wardCode).stream()
        .filter(staff -> NURSE_ROLES.contains(staff.role()))
        .map(staff -> new WardSnapshot.Nurse(staff.staffId(), staff.name()))
        .toList();
  }

  private Optional<EmrRoster> roster(String wardCode) {
    try {
      return Optional.of(emrPatientService.roster(wardCode));
    } catch (EmrUnavailableException e) {
      log.warn("Snapshot without patients: EMR roster never loaded ward={}", wardCode);
      return Optional.empty();
    }
  }

  private List<WardSnapshot.Patient> patients(
      String wardCode, EmrRoster roster, Optional<LayoutDocument> layout) {
    Map<String, String> zoneByRoom = new HashMap<>();
    layout.ifPresent(
        l ->
            l.zones().stream()
                .filter(zone -> zone.roomName() != null)
                .forEach(zone -> zoneByRoom.putIfAbsent(zone.roomName(), zone.id())));
    Map<String, String> tagByPatient = tagsByPatient(wardCode);
    return roster.patients().stream()
        .map(
            patient ->
                new WardSnapshot.Patient(
                    patient.emrPatientId(),
                    patient.name(),
                    zoneByRoom.get(patient.roomName()),
                    patient.roomName(),
                    bedLabel(patient),
                    patient.fallHighRisk(),
                    tagByPatient.get(patient.emrPatientId())))
        .toList();
  }

  /** 병동 환자 태그 중 지금 환자가 연결된 것. 환자 ID → 태그 장치 ID */
  private Map<String, String> tagsByPatient(String wardCode) {
    List<Device> tags = deviceService.listByWard(wardCode, Device.PATIENT_TAG);
    Map<UUID, String> patientByDevice =
        patientLinkService.currentPatients(tags.stream().map(Device::getId).toList());
    Map<String, String> tagByPatient = new HashMap<>();
    for (Device tag : tags) {
      String patient = patientByDevice.get(tag.getId());
      if (patient != null) {
        tagByPatient.putIfAbsent(patient, tag.getCode());
      }
    }
    return tagByPatient;
  }

  private static String bedLabel(EmrPatient patient) {
    return patient.bedNo() + "번 침상";
  }
}
