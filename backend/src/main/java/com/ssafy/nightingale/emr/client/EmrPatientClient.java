package com.ssafy.nightingale.emr.client;

import java.util.List;
import java.util.Optional;

/**
 * EMR 환자 명단 읽기. 매번 EMR 을 부르므로 다른 도메인은 이걸 직접 쓰지 않고 캐시가 있는 {@code emr.service.EmrPatientService} 를
 * 쓴다.
 *
 * <p>EMR 이 응답하지 않으면 {@link EmrUnavailableException}. 부르는 쪽(캐시)이 마지막 명단으로 버틴다.
 */
public interface EmrPatientClient {

  /** 병동의 입원 중인 환자. 모르는 병동이면 빈 목록 */
  List<EmrPatient> listAdmitted(String wardId);

  /** 환자 한 명. 퇴원 환자도 준다. 없으면 empty */
  Optional<EmrPatient> find(String emrPatientId);
}
