package com.ssafy.nightingale.charting.storage;

import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** DB 트랜잭션 밖에서 RustFS 객체를 지운 뒤 짧은 별도 트랜잭션으로 완료 시각을 남긴다. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
class AudioObjectDeleter {

  private final AudioObjectDeletionStore store;
  private final AudioObjectStorage storage;

  public void delete(UUID audioAssetId) {
    AudioObjectDeletionStore.Candidate candidate = store.pending(audioAssetId).orElse(null);
    if (candidate == null) {
      return;
    }
    storage.delete(candidate.objectKey());
    if (!store.markObjectDeleted(audioAssetId, Instant.now())) {
      log.debug("audio object delete completion already recorded audioAssetId={}", audioAssetId);
    }
  }
}
