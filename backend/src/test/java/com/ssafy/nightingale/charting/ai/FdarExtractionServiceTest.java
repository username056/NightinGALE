package com.ssafy.nightingale.charting.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.EvidenceRef;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.NullReason;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class FdarExtractionServiceTest {

  private static final UUID CAPTURE_ID = UUID.randomUUID();
  private static final String PATIENT = "김영희";
  private static final String OTHER_PATIENT = "박순자";

  @Mock private UtteranceRepository utteranceRepository;
  @Mock private FdarModelClient modelClient;
  @InjectMocks private FdarExtractionService service;

  private Utterance u1;
  private Utterance u2;
  private Utterance u3;

  @BeforeEach
  void setUp() {
    u1 = utterance(1, Speaker.NURSE, "김영희님 오늘 어디가 불편하세요? 옆 박순자님은요?", 0, 2000);
    u2 = utterance(2, Speaker.PATIENT, "아침부터 머리가 아파요. 5점 정도요.", 2100, 5000);
    u3 = utterance(3, Speaker.NURSE, "처방된 진통제 투여했어요.", 5200, 7000);
  }

  @Test
  void missingPatientNameNeverCallsTheModel() {
    assertThatThrownBy(() -> service.extract(new FdarExtractionCommand(CAPTURE_ID, " ", List.of())))
        .isInstanceOf(FdarExtractionException.class)
        .extracting("failure")
        .isEqualTo(FdarExtractionFailure.PRIVACY_CONTEXT_UNAVAILABLE);
    verify(modelClient, never()).generate(any());
  }

  @Test
  void sendsMaskedLinesWithTimeOrderedAliasesAndNoOriginalName() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID))
        .willReturn(List.of(u1, u2, u3));
    given(modelClient.generate(any())).willReturn(output(Map.of()));

    service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ConversationLine>> sent = ArgumentCaptor.forClass(List.class);
    verify(modelClient).generate(sent.capture());
    assertThat(sent.getValue())
        .extracting(ConversationLine::alias, ConversationLine::speaker, ConversationLine::text)
        .containsExactly(
            tuple("u1", Speaker.NURSE, "[PATIENT]님 오늘 어디가 불편하세요? 옆 [OTHER_PATIENT]님은요?"),
            tuple("u2", Speaker.PATIENT, "아침부터 머리가 아파요. 5점 정도요."),
            tuple("u3", Speaker.NURSE, "처방된 진통제 투여했어요."));
  }

  @Test
  void validFieldsKeepServerSideUtteranceRangesAndDropDuplicateRefs() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID))
        .willReturn(List.of(u1, u2, u3));
    given(modelClient.generate(any()))
        .willReturn(
            output(
                Map.of(
                    "focus", field("두통", "u2"),
                    "data", field("  아침부터 두통 호소함. NRS 5점임.  ", "u2", "u2", "u1"),
                    "action", field("진통제 투여함.", "u3"))));

    FdarExtractionResult result =
        service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    assertThat(result.fields()).containsOnlyKeys("focus", "data", "action");
    assertThat(result.fields().get("data").value()).isEqualTo("아침부터 두통 호소함. NRS 5점임.");
    assertThat(result.fields().get("data").evidence())
        .containsExactly(
            new EvidenceRef(u2.getId(), 2100, 5000), new EvidenceRef(u1.getId(), 0, 2000));
    assertThat(result.nulledFields()).isEmpty();
  }

  @Test
  void fieldLevelErrorsNullOnlyThatField() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID))
        .willReturn(List.of(u1, u2, u3));
    given(modelClient.generate(any()))
        .willReturn(
            output(
                Map.of(
                    "focus", field("두통", "u2"),
                    "data", field("두통 호소함."),
                    "action", field("진통제 투여함.", "u3", "u9"),
                    "response", field("박순자 통증 감소 표현함.", "u3"))));

    FdarExtractionResult result =
        service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    assertThat(result.fields()).containsOnlyKeys("focus");
    assertThat(result.nulledFields())
        .containsEntry("data", NullReason.NO_EVIDENCE)
        .containsEntry("action", NullReason.INVALID_REFERENCE)
        .containsEntry("response", NullReason.PATIENT_INFO_LEAKED);
  }

  @Test
  void actionCitingOnlyPatientUtterancesIsDropped() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID))
        .willReturn(List.of(u1, u2, u3));
    given(modelClient.generate(any()))
        .willReturn(output(Map.of("action", field("진통제 투여함.", "u2"))));

    FdarExtractionResult result =
        service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    assertThat(result.fields()).isEmpty();
    assertThat(result.nulledFields())
        .containsEntry("action", NullReason.ACTION_WITHOUT_NURSE_EVIDENCE);
  }

  @Test
  void overlongFieldsAreDropped() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID))
        .willReturn(List.of(u1, u2, u3));
    given(modelClient.generate(any()))
        .willReturn(
            output(
                Map.of(
                    "focus", field("두".repeat(FdarExtractionService.MAX_FOCUS_LENGTH + 1), "u2"),
                    "data", field("두통 호소함.", "u2"))));

    FdarExtractionResult result =
        service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    assertThat(result.fields()).containsOnlyKeys("data");
    assertThat(result.nulledFields()).containsEntry("focus", NullReason.TOO_LONG);
  }

  @Test
  void allNullOutputIsANormalEmptyResult() {
    given(utteranceRepository.findByCaptureIdOrderBySequence(CAPTURE_ID)).willReturn(List.of(u1));
    given(modelClient.generate(any()))
        .willReturn(output(Map.of("focus", field("   "), "data", field(null))));

    FdarExtractionResult result =
        service.extract(new FdarExtractionCommand(CAPTURE_ID, PATIENT, List.of(OTHER_PATIENT)));

    assertThat(result.fields()).isEmpty();
    assertThat(result.nulledFields()).isEmpty();
  }

  private static FdarModelOutput output(Map<String, FdarModelOutput.Field> given) {
    Map<String, FdarModelOutput.Field> fields = new HashMap<>();
    for (String key : FdarFieldKeys.ALL) {
      fields.put(key, given.getOrDefault(key, field(null)));
    }
    return new FdarModelOutput(fields);
  }

  private static FdarModelOutput.Field field(String value, String... refs) {
    return new FdarModelOutput.Field(value, List.of(refs));
  }

  private static Utterance utterance(
      int sequence, Speaker speaker, String text, long startMs, long endMs) {
    Utterance utterance =
        Utterance.transcribed(
            CAPTURE_ID, sequence, "SPEAKER_" + sequence, speaker, text, startMs, endMs, 0.9);
    ReflectionTestUtils.setField(utterance, "id", UUID.randomUUID());
    return utterance;
  }
}
