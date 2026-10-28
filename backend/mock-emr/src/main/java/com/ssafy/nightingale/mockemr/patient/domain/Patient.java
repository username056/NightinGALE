package com.ssafy.nightingale.mockemr.patient.domain;

import java.time.Instant;
import java.time.LocalDate;

/** EMR 환자와 입원 정보. 이름은 시연용 가명이다. */
public record Patient(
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

  public boolean isAdmittedIn(String wardId) {
    return status == PatientStatus.ADMITTED && this.wardId.equals(wardId);
  }
}
