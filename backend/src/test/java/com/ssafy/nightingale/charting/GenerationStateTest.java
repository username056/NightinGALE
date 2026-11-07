package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class GenerationStateTest {
  @Test
  void onlyAiResultsAndPatientSelectionDetermineGenerationState() {
    assertThat(GenerationState.of(PatientMatchStatus.REVIEW_REQUIRED, null, null, false))
        .isEqualTo(GenerationState.WAITING_PATIENT);
    assertThat(GenerationState.of(PatientMatchStatus.MATCHED, null, null, false))
        .isEqualTo(GenerationState.READY);
    assertThat(
            GenerationState.of(
                PatientMatchStatus.MATCHED, GenerationOutcome.SUCCEEDED, null, false))
        .isEqualTo(GenerationState.READY);
    assertThat(
            GenerationState.of(
                PatientMatchStatus.MATCHED, GenerationOutcome.TIMEOUT, Instant.now(), false))
        .isEqualTo(GenerationState.GENERATING);
    assertThat(
            GenerationState.of(
                PatientMatchStatus.MATCHED, GenerationOutcome.CONFIG_ERROR, null, false))
        .isEqualTo(GenerationState.FAILED);
    assertThat(
            GenerationState.of(PatientMatchStatus.MATCHED, GenerationOutcome.TIMEOUT, null, false))
        .isEqualTo(GenerationState.FAILED);
  }
}
