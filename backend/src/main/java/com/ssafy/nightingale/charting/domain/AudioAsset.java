package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.AudioAssetStatus;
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
import org.hibernate.annotations.UpdateTimestamp;

/** RustFS 원본 음성 객체의 소유권과 업로드 검증 메타데이터. 음성 바이트는 DB에 저장하지 않는다. */
@Entity
@Table(name = "audio_asset")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AudioAsset {

  /** 접수에 쓰이지 않은 채 보존 기간이 지나 시스템 정리기가 삭제한 자산의 감사 주체. */
  public static final String UNUSED_DELETED_BY = "system:unused-audio";

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "owner_staff_id", nullable = false, updatable = false)
  private String ownerStaffId;

  @Column(name = "client_upload_id", nullable = false, updatable = false)
  private UUID clientUploadId;

  @Column(name = "object_key", nullable = false, updatable = false)
  private String objectKey;

  @Column(name = "mime_type", nullable = false, updatable = false)
  private String mimeType;

  @Column(name = "size_bytes", nullable = false, updatable = false)
  private long sizeBytes;

  @Column(name = "duration_ms")
  private Long durationMs;

  /** SHA-256 base64. 필수(V7 ck_audio_asset_checksum_required, V7 이전 행은 예외) */
  @Column(length = 44, nullable = false, updatable = false)
  private String checksum;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private AudioAssetStatus status;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Column(name = "deleted_by")
  private String deletedBy;

  @Column(name = "object_deleted_at")
  private Instant objectDeletedAt;

  /** 업로드 URL을 발급할 새 음성 자산. 완료 검증 전까지 UPLOAD_PENDING이다. */
  public static AudioAsset pending(
      String ownerStaffId,
      UUID clientUploadId,
      String objectKey,
      String mimeType,
      long sizeBytes,
      String checksum) {
    AudioAsset asset = new AudioAsset();
    asset.ownerStaffId = ownerStaffId;
    asset.clientUploadId = clientUploadId;
    asset.objectKey = objectKey;
    asset.mimeType = mimeType;
    asset.sizeBytes = sizeBytes;
    asset.checksum = checksum;
    asset.status = AudioAssetStatus.UPLOAD_PENDING;
    return asset;
  }

  /** 확정 전 초안 폐기. Capture는 같은 트랜잭션에서 삭제되며 이 행은 객체 삭제 회수 근거로 남는다. */
  public void markDeleted(Instant deletedAt, String deletedBy) {
    this.status = AudioAssetStatus.DELETED;
    this.deletedAt = deletedAt;
    this.deletedBy = deletedBy;
  }

  /** 사용자 폐기와 달리 로컬 원본을 새 업로드 ID로 복구할 수 있는 보존 기간 만료인지. */
  public boolean isUnusedExpired() {
    return status == AudioAssetStatus.DELETED && UNUSED_DELETED_BY.equals(deletedBy);
  }
}
