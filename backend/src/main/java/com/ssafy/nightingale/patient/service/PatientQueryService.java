package com.ssafy.nightingale.patient.service;

import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse.MonitoringView;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse.PositionView;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.MonitoringStates;
import com.ssafy.nightingale.ward.dto.LayoutDocument.Zone;
import com.ssafy.nightingale.ward.service.LayoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 환자 조회(API-07). EMR 정보(emr 패키지)와 우리가 가진 태그 연결·위치·감시 상태(positioning 패키지)를 합친다.
 *
 * <p>위치는 지금 연결된 태그의 메모리 마지막 위치다. 그 위치가 이 환자 것으로 기록된 경우만 쓴다. 태그를 다른 환자에게 막 옮긴 직후(연결 동기화 1초 전)에 앞 환자의
 * 위치가 새 환자 위치로 보이지 않게 한다.
 */
@Service
@RequiredArgsConstructor
public class PatientQueryService {

  private final EmrPatientService emrPatientService;
  private final PatientLinkService patientLinkService;
  private final LivePositions livePositions;
  private final MonitoringStates monitoringStates;
  private final LayoutService layoutService;

  /**
   * @throws BusinessException EMR 명단에 없는 환자면 PATIENT_NOT_FOUND, 캐시에 없고 EMR 도 응답하지 않으면
   *     EMR_UNAVAILABLE
   */
  public PatientDetailResponse get(String emrPatientId) {
    EmrPatientLookup lookup =
        emrPatientService
            .lookup(emrPatientId)
            .orElseThrow(() -> new BusinessException(ErrorCode.PATIENT_NOT_FOUND));
    String tagId = patientLinkService.tagOf(emrPatientId).orElse(null);
    PositionView position =
        tagId == null
            ? null
            : livePositions
                .find(tagId)
                .filter(t -> emrPatientId.equals(t.last().emrPatientId()))
                .map(this::positionView)
                .orElse(null);
    MonitoringView monitoring =
        monitoringStates.of(emrPatientId).map(MonitoringView::of).orElse(null);
    return PatientDetailResponse.of(lookup, tagId, position, monitoring);
  }

  private PositionView positionView(Tracked tracked) {
    return PositionView.of(tracked.last(), zoneName(tracked.wardCode(), tracked.last().zoneId()));
  }

  /** 태그 병동 도면에서 구역 이름. 구역을 모르거나 병동에 도면이 없으면 null(위치는 그대로 준다) */
  private String zoneName(String wardCode, String zoneId) {
    if (wardCode == null || zoneId == null) {
      return null;
    }
    try {
      return layoutService.active(wardCode).zones().stream()
          .filter(zone -> zoneId.equals(zone.id()))
          .findFirst()
          .map(PatientQueryService::nameOf)
          .orElse(null);
    } catch (BusinessException e) {
      return null;
    }
  }

  private static String nameOf(Zone zone) {
    return zone.label() != null ? zone.label() : zone.roomName();
  }
}
