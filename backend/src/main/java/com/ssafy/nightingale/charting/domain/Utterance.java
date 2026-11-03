package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.Speaker;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/** 원본 음성의 시간순 화자 분리 STT 발화와 재생 구간. */
@Entity
@Table(name = "utterance")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Utterance {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "capture_id", nullable = false, updatable = false)
  private UUID captureId;

  @Column(nullable = false, updatable = false)
  private int sequence;

  @Column(name = "speaker_label", nullable = false, updatable = false)
  private String speakerLabel;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private Speaker speaker;

  @Column(nullable = false, updatable = false)
  private String text;

  @Column(name = "start_ms", nullable = false, updatable = false)
  private long startMs;

  @Column(name = "end_ms", nullable = false, updatable = false)
  private long endMs;

  @Column(updatable = false)
  private Double confidence;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  public static Utterance transcribed(
      UUID captureId,
      int sequence,
      String speakerLabel,
      Speaker speaker,
      String text,
      long startMs,
      long endMs,
      Double confidence) {
    Utterance utterance = new Utterance();
    utterance.captureId = captureId;
    utterance.sequence = sequence;
    utterance.speakerLabel = speakerLabel;
    utterance.speaker = speaker;
    utterance.text = text;
    utterance.startMs = startMs;
    utterance.endMs = endMs;
    utterance.confidence = confidence;
    return utterance;
  }
}
