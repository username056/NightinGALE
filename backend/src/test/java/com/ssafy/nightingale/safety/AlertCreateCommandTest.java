package com.ssafy.nightingale.safety;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.common.model.Source;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AlertCreateCommandTest {

  @Test
  void payloadWithNullValueIsAccepted() {
    Map<String, Object> payload = new HashMap<>();
    payload.put("score", null);
    payload.put("count", 1);

    AlertCreateCommand command = commandWith(payload);

    assertThat(command.payload()).containsEntry("score", null).containsEntry("count", 1);
  }

  @Test
  void payloadIsCopiedAndReadOnly() {
    Map<String, Object> payload = new HashMap<>();
    payload.put("score", 0.91);

    AlertCreateCommand command = commandWith(payload);
    payload.put("score", 0.1);

    assertThat(command.payload()).containsEntry("score", 0.91);
    assertThatThrownBy(() -> command.payload().put("score", 0.5))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void missingPayloadBecomesEmpty() {
    assertThat(commandWith(null).payload()).isEmpty();
  }

  private static AlertCreateCommand commandWith(Map<String, Object> payload) {
    return new AlertCreateCommand(
        "patient-tag-01:7f3a9c21:15231",
        AlertType.FALL_SUSPECT,
        Source.AUTO,
        "patient-tag-01",
        null,
        "ward-3",
        null,
        null,
        null,
        null,
        Instant.parse("2026-11-12T14:10:02.620Z"),
        payload);
  }
}
