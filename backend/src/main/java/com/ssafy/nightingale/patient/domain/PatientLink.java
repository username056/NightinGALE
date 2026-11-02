package com.ssafy.nightingale.patient.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * EMR 환자 ↔ 환자 태그 연결 이력. 환자 정보는 저장하지 않고 {@code emrPatientId} 만 둔다.
 *
 * <p>연결·해제 API(S15P31C101-270) 전까지는 읽기만 한다.
 */
@Entity
@Table(name = "patient_link")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PatientLink {

  @Id private UUID id;

  @Column(name = "emr_patient_id", nullable = false)
  private String emrPatientId;

  @Column(name = "device_id", nullable = false)
  private UUID deviceId;

  @Column(name = "linked_at", nullable = false)
  private Instant linkedAt;

  /** 연결 중이면 null */
  @Column(name = "unlinked_at")
  private Instant unlinkedAt;
}
