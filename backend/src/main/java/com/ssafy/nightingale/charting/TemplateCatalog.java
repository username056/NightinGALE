package com.ssafy.nightingale.charting;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 차팅 양식의 표시 이름, 필드 순서와 필수 여부. 값은 DB가 아니라 코드에서 버전 관리한다. */
@Component
public class TemplateCatalog {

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

  public TemplateDefinition get(TemplateType templateType) {
    TemplateDefinition definition = DEFINITIONS.get(templateType);
    if (definition == null) {
      throw new IllegalArgumentException("지원하지 않는 차팅 양식입니다: " + templateType);
    }
    return definition;
  }

  public boolean contains(TemplateType templateType, String fieldKey) {
    return get(templateType).fields().stream().anyMatch(field -> field.key().equals(fieldKey));
  }

  public record TemplateDefinition(String name, List<FieldDefinition> fields) {}

  public record FieldDefinition(String key, String label, boolean required) {}
}
