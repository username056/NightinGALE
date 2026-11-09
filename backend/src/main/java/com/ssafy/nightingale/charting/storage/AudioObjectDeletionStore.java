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

  @Transactional
  public boolean markObjectDeleted(UUID audioAssetId, Instant now) {
    return repository.markObjectDeleted(audioAssetId, AudioAssetStatus.DELETED, now) == 1;
  }

  record Candidate(UUID audioAssetId, String objectKey) {}
}
