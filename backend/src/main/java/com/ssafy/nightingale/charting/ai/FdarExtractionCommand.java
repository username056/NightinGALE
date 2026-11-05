package com.ssafy.nightingale.charting.ai;

import java.util.List;
import java.util.UUID;

/**
 * FDAR 추출 요청
 *
 * @param captureId 발화를 읽을 접수
 * @param patientName 자동 매칭된 환자의 EMR 이름. 마스킹·후검증 전용, GMS 로 보내지 않음
 * @param otherPatientNames 매칭 환자와 같은 병동의 다른 입원 환자 이름. 마스킹·후검증 전용
 */
public record FdarExtractionCommand(
    UUID captureId, String patientName, List<String> otherPatientNames) {

  public FdarExtractionCommand {
    // null·빈 이름 제외. List.copyOf 는 null 원소에서 NPE
    otherPatientNames =
        otherPatientNames == null
            ? List.of()
            : otherPatientNames.stream().filter(name -> name != null && !name.isBlank()).toList();
  }
}
