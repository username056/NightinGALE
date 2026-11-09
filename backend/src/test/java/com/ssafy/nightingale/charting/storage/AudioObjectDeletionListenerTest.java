package com.ssafy.nightingale.charting.storage;

import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.service.DraftDiscardedEvent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** AFTER_COMMIT 리스너가 요청 스레드에서 저장소를 호출하지 않고 worker에만 넘기는 계약. */
@ExtendWith(MockitoExtension.class)
class AudioObjectDeletionListenerTest {

  @Mock private AudioObjectDeletionWorker worker;
  @InjectMocks private AudioObjectDeletionListener listener;

  @Test
  void onlySubmitsTheDeletedAsset() {
    UUID audioAssetId = UUID.randomUUID();

    listener.on(
        new DraftDiscardedEvent(
            UUID.randomUUID(), audioAssetId, "P-0001", "ward-3", Instant.now()));

    verify(worker).submit(audioAssetId);
  }
}
