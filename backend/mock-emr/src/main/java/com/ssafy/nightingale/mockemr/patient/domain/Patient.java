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

  /**
   * 보낸 값만 바꾼 환자(MEMR-04). null 인 값은 그대로 둔다. updatedAt 은 값이 실제로 바뀔 때만 바뀐다. 같은 값을 다시 저장하면 자기 자신을 돌려주고
   * updatedAt 도 그대로 둔다.
   */
  public Patient withChanges(
      String roomName, Integer bedNo, Boolean fallHighRisk, PatientStatus status, Instant now) {
    Patient changed =
        new Patient(
            emrPatientId,
            wardId,
            name,
            birthDate,
            sex,
            roomName != null ? roomName : this.roomName,
            bedNo != null ? bedNo : this.bedNo,
            fallHighRisk != null ? fallHighRisk : this.fallHighRisk,
            diagnosis,
            admittedAt,
            status != null ? status : this.status,
            updatedAt);
    if (changed.equals(this)) {
      return this;
    }
    return new Patient(
        emrPatientId,
        wardId,
        name,
        birthDate,
        sex,
        changed.roomName,
        changed.bedNo,
        changed.fallHighRisk,
        diagnosis,
        admittedAt,
        changed.status,
        now);
  }
}
