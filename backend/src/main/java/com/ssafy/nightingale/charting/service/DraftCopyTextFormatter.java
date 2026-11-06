package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.DraftField;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** SEND_FAILED·COPIED 초안을 EMR 입력창에 붙여 넣을 FDAR 텍스트로 만든다. */
@Component
@RequiredArgsConstructor
public class DraftCopyTextFormatter {

  private static final Map<String, String> PREFIXES =
      Map.of("focus", "Focus", "data", "D", "action", "A", "response", "R");

  private final TemplateCatalog templateCatalog;

  public String format(TemplateType templateType, DraftStatus status, List<DraftField> fields) {
    if (status != DraftStatus.SEND_FAILED && status != DraftStatus.COPIED) {
      return null;
    }
    Map<String, String> values = new HashMap<>();
    for (DraftField field : fields) {
      values.put(field.getFieldKey(), field.getValue());
    }
    return templateCatalog.get(templateType).fields().stream()
        .filter(definition -> values.get(definition.key()) != null)
        .filter(definition -> !values.get(definition.key()).isBlank())
        .map(
            definition ->
                PREFIXES.getOrDefault(definition.key(), definition.key())
                    + ": "
                    + values.get(definition.key()))
        .reduce((left, right) -> left + "\n" + right)
        .orElse("");
  }
}
