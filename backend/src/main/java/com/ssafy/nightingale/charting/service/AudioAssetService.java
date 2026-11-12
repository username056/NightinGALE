package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.dto.AudioAssetResponse;
import com.ssafy.nightingale.charting.dto.AudioPlaybackResponse;
import com.ssafy.nightingale.charting.dto.AudioUploadCompleteRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateResponse;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.ObjectHead;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.PresignedPlayback;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.PresignedUpload;
import com.ssafy.nightingale.charting.storage.StorageUnavailableException;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * CHT-01 원본 음성 업로드 URL 발급·완료 검증, 재생 URL 발급
 *
 * <ul>
 *   <li>같은 {@code staffId + clientUploadId} 재요청은 기존 자산으로 합침
 *   <li>파일 내용 검사는 저장소가 업로드 때 함(서명된 SHA-256). complete 는 저장된 객체를 다시 대조하고 상태만 바꿈
 *   <li>상태 전이는 UPLOAD_PENDING → READY·FAILED 한 번뿐. READY·FAILED 는 종료 상태
 *   <li>저장소 장애·검증 불가는 503, 자산 상태는 그대로(앱이 재시도)
 * </ul>
 *
 * <p>{@code @Transactional} 금지. 붙이면 {@link AudioAssetWriter} 충돌 뒤 같은 트랜잭션에서 다시 조회 불가
 */
@Slf4j
@Service
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class AudioAssetService {

  private final AudioAssetRepository audioAssetRepository;
  private final AudioAssetWriter writer;
  private final AudioObjectStorage storage;

  /**
   * 업로드 URL 발급
   *
   * <ul>
   *   <li>처음 요청: 서명 가능 확인 → UPLOAD_PENDING 저장 → 서명. 서명 불가면 저장 전에 503(PENDING 행이 쌓이지 않게)
   *   <li>재요청: 선언(형식·크기·체크섬)이 같아야 함. READY 는 서명 없이 상태만, FAILED 는 409, PENDING 만 다시 서명
   *   <li>서명 가능 여부는 서명이 실제로 필요한 분기(새 요청, PENDING)에서만 확인. READY 복구는 저장소 공개 주소와 무관
   *   <li>동시 요청 충돌: 같은 업로드 ID 로 다시 조회될 때만 재요청으로 처리. 안 되면 원래 예외
   *   <li>응답 상태는 요청 시점 기준. 재요청이 PENDING 을 읽은 직후 다른 complete 가 READY 로 바꿔도 PENDING·새 URL 이 나갈 수 있음 →
   *       같은 파일을 다시 올려도 결과가 같고(서명된 체크섬), 최종 상태는 complete 응답이 알려 줌
   * </ul>
   */
  public AudioUploadCreateResponse issueUpload(String staffId, AudioUploadCreateRequest request) {
    Optional<AudioAsset> existing = find(staffId, request.clientUploadId());
    if (existing.isPresent()) {
      return reissue(existing.get(), request);
    }
    requireUploadSigning();
    AudioAsset created;
    try {
      created = writer.create(staffId, request);
    } catch (DataIntegrityViolationException conflict) {
      AudioAsset winner = find(staffId, request.clientUploadId()).orElseThrow(() -> conflict);
      log.info(
          "audio upload request raced, returning existing staffId={} clientUploadId={}",
          staffId,
          request.clientUploadId());
      return reissue(winner, request);
    }
    return presign(created);
  }

  private AudioUploadCreateResponse reissue(AudioAsset asset, AudioUploadCreateRequest request) {
    if (!sameDeclaration(asset, request)) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_UPLOAD_ID_REUSED);
    }
    return switch (asset.getStatus()) {
      case READY -> AudioUploadCreateResponse.ready(asset.getId());
      case FAILED -> throw new BusinessException(ErrorCode.CHARTING_AUDIO_FAILED);
      case DELETED -> throw deleted(asset);
      case UPLOAD_PENDING -> {
        requireUploadSigning();
        yield presign(asset);
      }
    };
  }

  /** 공개 주소(publicEndpoint) 미설정이면 503. 서명이 필요한 분기에서만 부름 */
  private void requireUploadSigning() {
    if (!storage.canPresignUpload()) {
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }
  }

  private static boolean sameDeclaration(AudioAsset asset, AudioUploadCreateRequest request) {
    return asset.getMimeType().equals(request.mimeType())
        && asset.getSizeBytes() == request.sizeBytes()
        && Objects.equals(asset.getChecksum(), request.checksum());
  }

  private AudioUploadCreateResponse presign(AudioAsset asset) {
    try {
      PresignedUpload upload =
          storage.presignUpload(
              asset.getObjectKey(), asset.getMimeType(), asset.getSizeBytes(), asset.getChecksum());
      return AudioUploadCreateResponse.pending(
          asset.getId(), upload.url(), upload.expiresAt(), upload.headers());
    } catch (StorageUnavailableException e) {
      log.warn("audio upload presign failed audioAssetId={}", asset.getId(), e);
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }
  }

  /**
   * 업로드 완료 검증
   *
   * <ul>
   *   <li>순서: 404 → 403 → 요청 체크섬 비교(409) → 상태 분기 → 저장소 HEAD → 조건부 전이
   *   <li>요청 체크섬은 상태 분기보다 먼저 비교. READY 자산에 다른 체크섬이 와도 409
   *   <li>READY 재요청은 처음 값 그대로 반환(다시 보낸 durationMs 무시)
   *   <li>객체 없음 409, 저장소 오류·크기·형식·체크섬 미반환 503. 둘 다 PENDING 유지
   *   <li>전이가 0건이면 다른 요청이 먼저 바꾼 것 → 다시 읽어 현재 상태로 응답
   * </ul>
   */
  public AudioAssetResponse complete(
      String staffId, UUID audioAssetId, AudioUploadCompleteRequest request) {
    AudioAsset asset =
        audioAssetRepository
            .findById(audioAssetId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    if (!asset.getOwnerStaffId().equals(staffId)) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_OWNED);
    }
    if (request.checksum() != null && !request.checksum().equals(asset.getChecksum())) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_UPLOAD_MISMATCH);
    }
    switch (asset.getStatus()) {
      case READY -> {
        return readyResponse(asset);
      }
      case FAILED -> throw new BusinessException(ErrorCode.CHARTING_AUDIO_FAILED);
      case DELETED -> throw deleted(asset);
      case UPLOAD_PENDING -> {
        // 아래에서 저장소 확인
      }
    }

    ObjectHead head =
        headOf(asset)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_UPLOADED));
    if (head.sizeBytes() == null || head.contentType() == null || head.checksumSha256() == null) {
      // 저장소가 크기·형식·체크섬 중 하나라도 안 돌려주면 불일치로 단정 불가 → FAILED 대신 503, PENDING 유지
      log.warn(
          "storage returned incomplete head audioAssetId={} size={} type={} checksum={}",
          audioAssetId,
          head.sizeBytes(),
          head.contentType(),
          head.checksumSha256() != null);
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }

    boolean matches = matches(asset, head);
    int updated =
        audioAssetRepository.transition(
            audioAssetId,
            AudioAssetStatus.UPLOAD_PENDING,
            matches ? AudioAssetStatus.READY : AudioAssetStatus.FAILED,
            matches ? request.durationMs() : null,
            Instant.now());
    if (updated == 0) {
      return currentState(audioAssetId);
    }
    if (!matches) {
      log.warn(
          "audio upload mismatch audioAssetId={} declared(size={}, type={}) stored(size={}, type={})",
          audioAssetId,
          asset.getSizeBytes(),
          asset.getMimeType(),
          head.sizeBytes(),
          head.contentType());
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_UPLOAD_MISMATCH);
    }
    return new AudioAssetResponse(audioAssetId, AudioAssetStatus.READY, request.durationMs());
  }

  private Optional<ObjectHead> headOf(AudioAsset asset) {
    try {
      return storage.head(asset.getObjectKey());
    } catch (StorageUnavailableException e) {
      log.warn("audio object head failed audioAssetId={}", asset.getId(), e);
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }
  }

  /** 발급 때 선언한 값과 저장된 객체 비교. Content-Type 은 매개변수(;charset 등)·대소문자 무시 */
  private static boolean matches(AudioAsset asset, ObjectHead head) {
    return head.sizeBytes() == asset.getSizeBytes()
        && mediaType(asset.getMimeType()).equals(mediaType(head.contentType()))
        && head.checksumSha256().equals(asset.getChecksum());
  }

  private static String mediaType(String contentType) {
    if (contentType == null) {
      return "";
    }
    int semicolon = contentType.indexOf(';');
    String type = semicolon < 0 ? contentType : contentType.substring(0, semicolon);
    return type.trim().toLowerCase(Locale.ROOT);
  }

  /** 조건부 전이 0건 뒤. 다른 요청이 남긴 종료 상태로 응답 */
  private AudioAssetResponse currentState(UUID audioAssetId) {
    AudioAsset current =
        audioAssetRepository
            .findById(audioAssetId)
            .orElseThrow(() -> new IllegalStateException("전이 중 사라진 음성 자산: " + audioAssetId));
    return switch (current.getStatus()) {
      case READY -> readyResponse(current);
      case FAILED -> throw new BusinessException(ErrorCode.CHARTING_AUDIO_FAILED);
      case DELETED -> throw deleted(current);
      case UPLOAD_PENDING ->
          throw new IllegalStateException("전이 0건인데 아직 UPLOAD_PENDING: " + audioAssetId);
    };
  }

  /** 시스템 보존 만료만 앱이 새 업로드 ID로 복구할 수 있다. 사용자 폐기는 다시 만들면 안 된다. */
  private static BusinessException deleted(AudioAsset asset) {
    return new BusinessException(
        asset.isUnusedExpired()
            ? ErrorCode.CHARTING_AUDIO_EXPIRED
            : ErrorCode.CHARTING_AUDIO_DELETED);
  }

  /**
   * 재생 URL 발급
   *
   * <ul>
   *   <li>권한: NURSE 전체. 작성자 본인 제한 없음(초안 조회와 같음)
   *   <li>순서: 404 → READY 아님 409 → 서명. READY 외 상태는 하나씩 나열하지 않고 모두 409
   *   <li>초안 상태와 무관. 확정·전송·복사 뒤에도 READY 인 동안 재생(보존 기간 정책 확정 시 변경)
   *   <li>서명 전 저장소 HEAD 없음. DB READY 기준이라 객체가 유실됐으면 재생할 때 저장소가 404
   *   <li>발급한 URL 은 로그에 남기지 않음(서명이 곧 열람 권한)
   * </ul>
   */
  public AudioPlaybackResponse issuePlayback(UUID audioAssetId) {
    AudioAsset asset =
        audioAssetRepository
            .findById(audioAssetId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    if (asset.getStatus() != AudioAssetStatus.READY) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_PLAYABLE);
    }
    try {
      PresignedPlayback playback = storage.presignPlayback(asset.getObjectKey());
      return new AudioPlaybackResponse(playback.url(), playback.expiresAt());
    } catch (StorageUnavailableException e) {
      log.warn("audio playback presign failed audioAssetId={}", asset.getId(), e);
      throw new BusinessException(ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    }
  }

  private static AudioAssetResponse readyResponse(AudioAsset asset) {
    return new AudioAssetResponse(asset.getId(), AudioAssetStatus.READY, asset.getDurationMs());
  }

  private Optional<AudioAsset> find(String staffId, UUID clientUploadId) {
    return audioAssetRepository.findByOwnerStaffIdAndClientUploadId(staffId, clientUploadId);
  }
}
