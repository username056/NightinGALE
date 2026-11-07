package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.TemplateType;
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

/** 한 번의 라운딩 대화 접수. 직원별 clientCaptureId로 Android 재시도를 식별한다. */
@Entity
@Table(name = "capture")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Capture {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "staff_id", nullable = false, updatable = false)
  private String staffId;

  @Column(name = "client_capture_id", nullable = false, updatable = false)
  private UUID clientCaptureId;

  @Column(name = "audio_asset_id", nullable = false, updatable = false)
  private UUID audioAssetId;

  @Enumerated(EnumType.STRING)
  @Column(name = "template_type", nullable = false, updatable = false)
  private TemplateType templateType;

  @Column(name = "captured_at", nullable = false, updatable = false)
  private Instant capturedAt;

  @Column(name = "alert_id", updatable = false)
  private UUID alertId;

  /** 접수 간호사 병동(JWT, EMR 병동 코드). 이전 행은 null */
  @Column(name = "ward_id", updatable = false)
  private String wardId;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** 검증을 마친 음성 자산과 STT 발화를 묶을 새 Capture. */
  public static Capture record(
      String staffId,
      UUID clientCaptureId,
      UUID audioAssetId,
      TemplateType templateType,
      Instant capturedAt,
      UUID alertId,
      String wardId) {
    Capture capture = new Capture();
    capture.staffId = staffId;
    capture.clientCaptureId = clientCaptureId;
    capture.audioAssetId = audioAssetId;
    capture.templateType = templateType;
    capture.capturedAt = capturedAt;
    capture.alertId = alertId;
    capture.wardId = wardId;
    return capture;
  }
}
