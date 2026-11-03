package com.ssafy.nightingale.mockemr.patient.dto;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import com.ssafy.nightingale.mockemr.patient.domain.PatientStatus;
import java.time.Instant;
import java.time.LocalDate;

/** 환자 한 명(MEMR-02 명단 항목, MEMR-03). wardId 는 받는 서버가 환자 한 명을 병동 명단 캐시에 넣을 때 쓴다. */
public record PatientResponse(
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
    PatientStatus status,
    Instant updatedAt) {

  public static PatientResponse from(Patient patient) {
    return new PatientResponse(
        patient.emrPatientId(),
        patient.wardId(),
        patient.name(),
        patient.birthDate(),
        patient.sex(),
        patient.roomName(),
        patient.bedNo(),
        patient.fallHighRisk(),
        patient.diagnosis(),
        patient.admittedAt(),
        patient.status(),
        patient.updatedAt());
  }
}
