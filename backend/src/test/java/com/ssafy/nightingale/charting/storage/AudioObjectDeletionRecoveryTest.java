package com.ssafy.nightingale.charting.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AudioObjectDeletionRecoveryTest {

  @Mock private AudioObjectDeletionStore store;
  @Mock private AudioObjectDeletionWorker worker;
  @Mock private NightingaleProperties properties;
  @Mock private NightingaleProperties.Storage settings;

  private AudioObjectDeletionRecovery recovery;

  @BeforeEach
  void setUp() {
    given(properties.storage()).willReturn(settings);
    given(settings.deletionBatchSize()).willReturn(2);
    given(settings.deletionGrace()).willReturn(Duration.ofMinutes(1));
    recovery = new AudioObjectDeletionRecovery(store, worker, properties);
  }

  @Test
  void submitsOnlyThroughTheBoundedWorker() {
    UUID first = UUID.randomUUID();
    UUID duplicate = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    given(worker.activeCount()).willReturn(0);
    given(store.candidates(any(), eq(2))).willReturn(List.of(first, duplicate, second));
    given(worker.submit(first)).willReturn(AudioObjectDeletionWorker.Submission.QUEUED);
    given(worker.submit(duplicate)).willReturn(AudioObjectDeletionWorker.Submission.ALREADY_QUEUED);
    given(worker.submit(second)).willReturn(AudioObjectDeletionWorker.Submission.QUEUED);

    assertThat(recovery.recover()).isEqualTo(2);

    verify(worker).submit(first);
    verify(worker).submit(duplicate);
    verify(worker).submit(second);
  }

  @Test
  void marksUnusedAudioOlderThanTheRetentionBeforeRecovering() {
    given(settings.unusedAudioRetention()).willReturn(Duration.ofHours(24));
    given(worker.activeCount()).willReturn(0);
    given(store.candidates(any(), eq(2))).willReturn(List.of());
    Instant before = Instant.now();

    recovery.recover();

    ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
    verify(store).markUnusedDeleted(cutoff.capture(), any());
    assertThat(cutoff.getValue())
        .isBeforeOrEqualTo(before.minus(Duration.ofHours(24)).plusSeconds(5))
        .isAfterOrEqualTo(before.minus(Duration.ofHours(24)).minusSeconds(5));
  }
}
