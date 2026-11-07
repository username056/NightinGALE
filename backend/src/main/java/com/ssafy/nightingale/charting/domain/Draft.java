package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** GMS가 만들고 간호사가 환자·필드를 검토해 확정하는 차팅 초안. */
@Entity
@Table(name = "draft")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Draft {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "capture_id", nullable = false, updatable = false)
  private UUID captureId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private DraftStatus status;

  @Column(name = "emr_patient_id")
  private String emrPatientId;

  @Enumerated(EnumType.STRING)
  @Column(name = "patient_match_status", nullable = false)
  private PatientMatchStatus patientMatchStatus;

  @Enumerated(EnumType.STRING)
  @Column(name = "patient_match_method")
  private PatientMatchMethod patientMatchMethod;

  @Column(name = "patient_match_reason")
  private String patientMatchReason;

  /** 생성 시 자동 매칭 결과. 간호사가 환자를 교정해도 바꾸지 않는다(자동 매칭 정확도 지표). */
  @Enumerated(EnumType.STRING)
  @Column(name = "initial_match_status", nullable = false, updatable = false)
  private PatientMatchStatus initialMatchStatus;

  @Enumerated(EnumType.STRING)
  @Column(name = "initial_match_method", updatable = false)
  private PatientMatchMethod initialMatchMethod;

  @Column(name = "initial_emr_patient_id", updatable = false)
  private String initialEmrPatientId;

  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  @Column(name = "confirmed_by")
  private String confirmedBy;

  @Column(name = "copied_at")
  private Instant copiedAt;

  @Column(name = "copied_by")
  private String copiedBy;

  @Enumerated(EnumType.STRING)
  @Column(name = "generation_outcome")
  private GenerationOutcome generationOutcome;

  @Column(name = "generation_attempt", nullable = false)
  private int generationAttempt;

  @Column(name = "next_generation_at")
  private Instant nextGenerationAt;

  /** AI 참고본 revision. 간호사 편집용 version과 독립이다. */
  @Column(name = "generation_revision", nullable = false)
  private int generationRevision;

  public void invalidateGeneration() {
    this.generationRevision++;
  }

  public void recordGeneration(GenerationOutcome outcome, int attempt, Instant next) {
    this.generationOutcome = outcome;
    this.generationAttempt = attempt;
    this.nextGenerationAt = next;
  }

  public void touch(Instant now) {
    this.updatedAt = now;
  }

  public void assignPatient(String patientId) {
    this.emrPatientId = patientId;
    this.patientMatchStatus = PatientMatchStatus.MATCHED;
    this.patientMatchMethod = PatientMatchMethod.MANUAL;
    this.patientMatchReason = "간호사 직접 지정";
  }

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(nullable = false)
  private int version;

  /** 자동 매칭으로 환자가 정해진 새 초안. 간호사가 고른 환자(MANUAL)로는 만들지 않는다. */
  public static Draft matched(
      UUID captureId, String emrPatientId, PatientMatchMethod method, String patientMatchReason) {
    if (method == PatientMatchMethod.MANUAL) {
      throw new IllegalArgumentException("초안 생성 시 매칭 방법은 자동 매칭이어야 한다");
    }
    Draft draft = new Draft();
    draft.captureId = captureId;
    draft.status = DraftStatus.DRAFT;
    draft.emrPatientId = emrPatientId;
    draft.patientMatchStatus = PatientMatchStatus.MATCHED;
    draft.patientMatchMethod = method;
    draft.patientMatchReason = patientMatchReason;
    draft.initialMatchStatus = PatientMatchStatus.MATCHED;
    draft.initialMatchMethod = method;
    draft.initialEmrPatientId = emrPatientId;
    return draft;
  }

  /** 후보가 없거나 여러 명이라 간호사의 환자 선택을 기다리는 새 초안. */
  public static Draft reviewRequired(UUID captureId, String patientMatchReason) {
    Draft draft = new Draft();
    draft.captureId = captureId;
    draft.status = DraftStatus.DRAFT;
    draft.patientMatchStatus = PatientMatchStatus.REVIEW_REQUIRED;
    draft.patientMatchReason = patientMatchReason;
    draft.initialMatchStatus = PatientMatchStatus.REVIEW_REQUIRED;
    return draft;
  }
}
