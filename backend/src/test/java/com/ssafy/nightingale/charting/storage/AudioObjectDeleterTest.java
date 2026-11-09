package com.ssafy.nightingale.charting.storage;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AudioObjectDeleterTest {

  @Mock private AudioObjectDeletionStore store;
  @Mock private AudioObjectStorage storage;
  @InjectMocks private AudioObjectDeleter deleter;

  @Test
  void deletesOutsideTheDbTransactionThenRecordsCompletion() {
    UUID id = UUID.randomUUID();
    given(store.pending(id))
        .willReturn(Optional.of(new AudioObjectDeletionStore.Candidate(id, "recordings/a.m4a")));
    given(store.markObjectDeleted(any(), any())).willReturn(true);

    deleter.delete(id);

    verify(storage).delete("recordings/a.m4a");
    verify(store).markObjectDeleted(any(), any());
  }

  @Test
  void storageFailureLeavesTheCandidateForRecovery() {
    UUID id = UUID.randomUUID();
    given(store.pending(id))
        .willReturn(Optional.of(new AudioObjectDeletionStore.Candidate(id, "recordings/a.m4a")));
    org.mockito.Mockito.doThrow(new StorageUnavailableException("down"))
        .when(storage)
        .delete("recordings/a.m4a");

    assertThatThrownBy(() -> deleter.delete(id)).isInstanceOf(StorageUnavailableException.class);

    verify(store, never()).markObjectDeleted(any(), any());
  }
}
