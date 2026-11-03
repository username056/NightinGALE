package com.ssafy.nightingale.emr.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.time.LocalDate;

/**
 * EMR 명단의 환자 한 명. Mock EMR MEMR-02·03 응답과 같은 필드(노션 인터페이스 명세서 '공유 데이터 형식').
 *
 * <p>이름·진단은 메모리에만 두고 DB 에 저장하지 않는다. 로그에는 {@code emrPatientId} 만 쓴다.
 *
 * @param wardId 입원 병동. 환자 한 명을 받았을 때 어느 병동 명단에 넣을지 정한다
 * @param updatedAt EMR 이 이 환자 정보를 마지막으로 바꾼 시각. 변경 감지(EMR-03)에 쓴다
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EmrPatient(
    String emrPatientId,
    String wardId,
    String name,
    LocalDate birthDate,
    String sex,
    String roomName,
    int bedNo,
    boolean fallHighRisk,
    String diagnosis,
    LocalDate admittedAt,
    EmrPatientStatus status,
    Instant updatedAt) {}
