package com.ssafy.nightingale.charting;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 차팅 양식의 표시 이름, 필드 순서와 필수 여부. 값은 DB가 아니라 코드에서 버전 관리한다. */
@Component
public class TemplateCatalog {

  /** 낙상 후속 기록의 Focus */
  public static final String FALL_FOCUS = "낙상";

  private static final List<FieldDefinition> FOCUS_DAR =
      List.of(
          new FieldDefinition("focus", "Focus", true),
          new FieldDefinition("data", "D (Data)", false),
          new FieldDefinition("action", "A (Action)", false),
          new FieldDefinition("response", "R (Response)", false));

  private static final Map<TemplateType, TemplateDefinition> DEFINITIONS =
      Map.of(
          TemplateType.ROUNDING,
          new TemplateDefinition("라운딩", FOCUS_DAR),
          TemplateType.FALL_FOLLOWUP,
          new TemplateDefinition("낙상 후속 기록", FOCUS_DAR));

  /**
   * 양식이 정해 주는 AI 참고값. 대화 내용과 상관없이 이 값을 AI 참고본에 보인다(웹은 간호사 칸이 비어 있으면 AI 참고값으로 미리 채움)
   *
   * <ul>
   *   <li>낙상 후속 기록의 Focus 는 항상 "낙상"
   *   <li>DB({@code draft_field.initial_value})에는 쓰지 않고 응답을 만들 때만 덮는다. 재생성 판단(AI 값이 하나라도 있으면 재시도 안
   *       함)을 바꾸지 않으려고
   * </ul>
   */
  private static final Map<TemplateType, Map<String, String>> AI_PRESETS =
      Map.of(TemplateType.FALL_FOLLOWUP, Map.of("focus", FALL_FOCUS));

  public TemplateDefinition get(TemplateType templateType) {
    TemplateDefinition definition = DEFINITIONS.get(templateType);
    if (definition == null) {
      throw new IllegalArgumentException("지원하지 않는 차팅 양식입니다: " + templateType);
    }
    return definition;
  }

  /** 양식이 정해 주는 AI 참고값({@link #AI_PRESETS}). 없으면 null */
  public String aiPreset(TemplateType templateType, String fieldKey) {
    return AI_PRESETS.getOrDefault(templateType, Map.of()).get(fieldKey);
  }

  public boolean contains(TemplateType templateType, String fieldKey) {
    return get(templateType).fields().stream().anyMatch(field -> field.key().equals(fieldKey));
  }

  public record TemplateDefinition(String name, List<FieldDefinition> fields) {}

  public record FieldDefinition(String key, String label, boolean required) {}
}
