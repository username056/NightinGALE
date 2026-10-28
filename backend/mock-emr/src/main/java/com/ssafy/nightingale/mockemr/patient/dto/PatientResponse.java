package com.ssafy.nightingale.mockemr.patient.dto;

import com.ssafy.nightingale.mockemr.patient.domain.Patient;
import com.ssafy.nightingale.mockemr.patient.domain.PatientStatus;
import java.time.Instant;
import java.time.LocalDate;

/** 환자 한 명(MEMR-02 명단 항목, MEMR-03). 명세 필드 그대로라 wardId 는 넣지 않는다. */
public record PatientResponse(
    String emrPatientId,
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
