package com.ssafy.nightingale.charting.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 차팅 필드 값의 근거 발화와 원본 음성 재생 구간. */
@Entity
@Table(name = "draft_field_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DraftFieldEvidence {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "draft_field_id", nullable = false, updatable = false)
  private UUID draftFieldId;

  /** 필드와 근거 발화가 같은 접수에 속함을 복합 FK로 보장하기 위한 값. */
  @Column(name = "capture_id", nullable = false, updatable = false)
  private UUID captureId;

  @Column(name = "utterance_id", nullable = false, updatable = false)
  private UUID utteranceId;

  @Column(name = "start_ms", nullable = false, updatable = false)
  private long startMs;

  @Column(name = "end_ms", nullable = false, updatable = false)
  private long endMs;

  /**
   * 필드 값의 근거 발화와 재생 구간을 연결한다. 발화는 필드와 같은 접수의 것이어야 하고, 구간은 발화 구간 안에 있어야 한다. 접수 일치는 DB 복합 FK로도 막지만,
   * 구간 범위는 테이블을 넘는 비교라 여기서만 확인한다.
   */
  public static DraftFieldEvidence link(
      DraftField field, Utterance utterance, long startMs, long endMs) {
    UUID fieldId = Objects.requireNonNull(field.getId(), "저장된 필드에만 근거를 연결할 수 있다");
    UUID utteranceId = Objects.requireNonNull(utterance.getId(), "저장된 발화만 근거로 쓸 수 있다");
    if (!field.getCaptureId().equals(utterance.getCaptureId())) {
      throw new IllegalArgumentException("근거 발화는 필드와 같은 접수의 발화여야 한다");
    }
    if (startMs < utterance.getStartMs() || endMs > utterance.getEndMs() || endMs < startMs) {
      throw new IllegalArgumentException("근거 구간은 발화 구간 안에 있어야 한다");
    }
    DraftFieldEvidence evidence = new DraftFieldEvidence();
    evidence.draftFieldId = fieldId;
    evidence.captureId = field.getCaptureId();
    evidence.utteranceId = utteranceId;
    evidence.startMs = startMs;
    evidence.endMs = endMs;
    return evidence;
  }
}
