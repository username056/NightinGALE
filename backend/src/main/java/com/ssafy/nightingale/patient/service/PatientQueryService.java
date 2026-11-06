package com.ssafy.nightingale.patient.service;

import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse.MonitoringView;
import com.ssafy.nightingale.positioning.MonitoringStates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 환자 조회(API-07). EMR 정보(emr 패키지)와 우리가 가진 태그 연결·감시 상태(positioning 패키지)를 합친다. */
@Service
@RequiredArgsConstructor
public class PatientQueryService {

  private final EmrPatientService emrPatientService;
  private final PatientLinkService patientLinkService;
  private final MonitoringStates monitoringStates;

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
    MonitoringView monitoring =
        monitoringStates.of(emrPatientId).map(MonitoringView::of).orElse(null);
    return PatientDetailResponse.of(lookup, tagId, monitoring);
  }
}
