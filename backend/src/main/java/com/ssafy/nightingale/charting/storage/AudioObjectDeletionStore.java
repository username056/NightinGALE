package com.ssafy.nightingale.charting.storage;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** RustFS 객체 삭제 worker와 회수기가 공유하는 짧은 DB 작업. 저장소 호출 중에는 트랜잭션을 잡지 않는다. */
@Component
@RequiredArgsConstructor
class AudioObjectDeletionStore {

  /** 접수 전 상태. 접수에 쓰였으면 Capture 가 있어 대상에서 빠진다 */
  private static final List<AudioAssetStatus> UNUSED =
      List.of(AudioAssetStatus.UPLOAD_PENDING, AudioAssetStatus.READY, AudioAssetStatus.FAILED);

  /** 사람이 아닌 정리 작업이 지웠다는 감사 표시 */
  static final String UNUSED_DELETED_BY = "system:unused-audio";

  private final AudioAssetRepository repository;

  @Transactional(readOnly = true)
  public Optional<Candidate> pending(UUID audioAssetId) {
    return repository
        .findById(audioAssetId)
        .filter(asset -> asset.getStatus() == AudioAssetStatus.DELETED)
        .filter(asset -> asset.getObjectDeletedAt() == null)
        .map(asset -> new Candidate(asset.getId(), asset.getObjectKey()));
  }

  @Transactional(readOnly = true)
  public List<UUID> candidates(Instant deletedBefore, int limit) {
    return repository
        .findByStatusAndObjectDeletedAtIsNullAndDeletedAtLessThanEqualOrderByDeletedAtAscIdAsc(
            AudioAssetStatus.DELETED, deletedBefore, PageRequest.of(0, limit))
        .stream()
        .map(AudioAsset::getId)
        .toList();
  }

  /** 접수에 쓰이지 않은 채 {@code before} 전에 만든 음성을 삭제 처리한다. 다음 회수에서 객체가 지워진다 */
  @Transactional
  public int markUnusedDeleted(Instant before, Instant now) {
    return repository.markUnusedDeleted(
        UNUSED, before, now, AudioAssetStatus.DELETED, UNUSED_DELETED_BY);
  }

  @Transactional
  public boolean markObjectDeleted(UUID audioAssetId, Instant now) {
    return repository.markObjectDeleted(audioAssetId, AudioAssetStatus.DELETED, now) == 1;
  }

  record Candidate(UUID audioAssetId, String objectKey) {}
}
