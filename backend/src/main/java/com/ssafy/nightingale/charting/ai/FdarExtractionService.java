package com.ssafy.nightingale.charting.ai;

import com.ssafy.nightingale.charting.ChartingFieldLimits;
import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.EvidenceRef;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.ExtractedField;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult.NullReason;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 발화 → 검증된 FDAR(#319)
 *
 * <ul>
 *   <li>트랜잭션 없음: 발화 조회 후 외부 호출 동안 DB 커넥션 미점유(open-in-view 꺼짐)
 *   <li>환자 이름 없으면 GMS 미호출(PRIVACY_CONTEXT_UNAVAILABLE)
 *   <li>마스킹·후검증 대상: 매칭 환자 + 같은 병동 다른 입원 환자 이름({@link ConversationPseudonymizer})
 *   <li>근거 검증 범위: 별칭 존재와 이번 Capture 소속까지. 문장과 발화의 의미 일치는 간호사 확인
 *   <li>필드 단위 오류는 그 필드만 null: 근거 없음, 잘못된 별칭, 간호사 발화 근거 없는 action, 길이 초과, 환자 식별 정보·토큰 포함
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class FdarExtractionService {

  private static final String ALIAS_PREFIX = "u";
  static final int MAX_FOCUS_LENGTH = ChartingFieldLimits.FOCUS_MAX_LENGTH;
  static final int MAX_FIELD_LENGTH = ChartingFieldLimits.OTHER_MAX_LENGTH;

  private final UtteranceRepository utteranceRepository;
  private final FdarModelClient modelClient;

  /**
   * @throws FdarExtractionException 전체 실패. 부분 결과 없음
   */
  public FdarExtractionResult extract(FdarExtractionCommand command) {
    String patientName = command.patientName() == null ? "" : command.patientName().strip();
    if (patientName.isEmpty()) {
      throw new FdarExtractionException(FdarExtractionFailure.PRIVACY_CONTEXT_UNAVAILABLE);
    }
    ConversationPseudonymizer pseudonymizer =
        ConversationPseudonymizer.of(patientName, command.otherPatientNames());
    List<Utterance> utterances =
        utteranceRepository.findByCaptureIdOrderBySequence(command.captureId());
    if (utterances.isEmpty()) {
      return FdarExtractionResult.empty();
    }

    Map<String, Utterance> byAlias = new HashMap<>();
    List<ConversationLine> lines = new ArrayList<>(utterances.size());
    for (int index = 0; index < utterances.size(); index++) {
      Utterance utterance = utterances.get(index);
      String alias = ALIAS_PREFIX + (index + 1);
      byAlias.put(alias, utterance);
      lines.add(
          new ConversationLine(
              alias, utterance.getSpeaker(), pseudonymizer.mask(utterance.getText())));
    }

    FdarModelOutput output = modelClient.generate(lines);
    return validate(output, byAlias, pseudonymizer);
  }

  static FdarExtractionResult validate(
      FdarModelOutput output,
      Map<String, Utterance> byAlias,
      ConversationPseudonymizer pseudonymizer) {
    Map<String, ExtractedField> fields = new LinkedHashMap<>();
    Map<String, NullReason> nulled = new LinkedHashMap<>();
    for (String key : FdarFieldKeys.ALL) {
      FdarModelOutput.Field field = output.fields().get(key);
      String value = field == null ? null : normalized(field.value());
      if (value == null) {
        continue;
      }
      Set<String> refs = new LinkedHashSet<>();
      for (String ref : field.evidenceRefs()) {
        if (ref != null && !ref.isBlank()) {
          refs.add(ref.strip());
        }
      }
      if (refs.isEmpty()) {
        nulled.put(key, NullReason.NO_EVIDENCE);
        continue;
      }
      if (!byAlias.keySet().containsAll(refs)) {
        nulled.put(key, NullReason.INVALID_REFERENCE);
        continue;
      }
      if (FdarFieldKeys.ACTION.equals(key) && !hasNurseEvidence(refs, byAlias)) {
        nulled.put(key, NullReason.ACTION_WITHOUT_NURSE_EVIDENCE);
        continue;
      }
      if (value.length() > maxLength(key)) {
        nulled.put(key, NullReason.TOO_LONG);
        continue;
      }
      if (pseudonymizer.containsPatientInfo(value)) {
        nulled.put(key, NullReason.PATIENT_INFO_LEAKED);
        continue;
      }
      List<EvidenceRef> evidence = new ArrayList<>(refs.size());
      for (String ref : refs) {
        Utterance utterance = byAlias.get(ref);
        evidence.add(
            new EvidenceRef(utterance.getId(), utterance.getStartMs(), utterance.getEndMs()));
      }
      fields.put(key, new ExtractedField(value, evidence));
    }
    return new FdarExtractionResult(fields, nulled);
  }

  /** Action 은 간호사의 실제 행위만. 화자 분리 결과(UNKNOWN 등)를 간호사로 간주하지 않음 */
  private static boolean hasNurseEvidence(Set<String> refs, Map<String, Utterance> byAlias) {
    for (String ref : refs) {
      if (byAlias.get(ref).getSpeaker() == Speaker.NURSE) {
        return true;
      }
    }
    return false;
  }

  /** Focus 는 짧은 명사형. 나머지는 요약이 아닌 대화 옮겨 적기를 걸러낼 정도의 넉넉한 한도 */
  static int maxLength(String key) {
    return ChartingFieldLimits.maxLength(key);
  }

  private static String normalized(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
