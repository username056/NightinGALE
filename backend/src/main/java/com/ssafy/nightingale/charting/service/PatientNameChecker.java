package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftWarningCode;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.FieldView;
import com.ssafy.nightingale.charting.dto.DraftReviewResponse.WarningView;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 현재 환자 병동의 다른 환자 이름이 초안 필드에 들어갔는지 비차단 경고를 만든다. */
@Component
@RequiredArgsConstructor
public class PatientNameChecker {

  private final EmrPatientService emrPatientService;

  public List<WarningView> warnings(Draft draft, List<FieldView> fields) {
    if (draft.getPatientMatchStatus() == PatientMatchStatus.REVIEW_REQUIRED) {
      return List.of();
    }
    try {
      Optional<EmrPatient> current = emrPatientService.find(draft.getEmrPatientId());
      if (current.isEmpty()) {
        return List.of();
      }
      EmrPatient currentPatient = current.get();
      if (currentPatient.wardId() == null || currentPatient.wardId().isBlank()) {
        return List.of();
      }
      String currentName = currentPatient.name();
      Set<String> otherNames = new LinkedHashSet<>();
      for (EmrPatient patient : emrPatientService.roster(currentPatient.wardId()).patients()) {
        String name = patient.name();
        if (name == null || name.isBlank() || name.equals(currentName)) {
          continue;
        }
        otherNames.add(name);
      }
      List<WarningView> warnings = new ArrayList<>();
      for (FieldView field : fields) {
        if (field.value() == null || field.value().isBlank()) {
          continue;
        }
        for (String name : otherNames) {
          if (containsUncoveredName(field.value(), name, currentName)) {
            warnings.add(
                new WarningView(DraftWarningCode.OTHER_PATIENT_NAME, field.fieldKey(), name));
          }
        }
      }
      return List.copyOf(warnings);
    } catch (EmrUnavailableException e) {
      return unavailable();
    }
  }

  /** 다른 환자 이름이 현재 환자 이름의 일부로만 등장하면 제외하고, 독립적으로 등장한 구간이 있으면 경고한다. */
  private static boolean containsUncoveredName(String value, String otherName, String currentName) {
    int from = 0;
    int otherStart;
    while ((otherStart = value.indexOf(otherName, from)) >= 0) {
      int otherEnd = otherStart + otherName.length();
      if (!coveredByCurrentName(value, currentName, otherStart, otherEnd)) {
        return true;
      }
      from = otherStart + 1;
    }
    return false;
  }

  private static boolean coveredByCurrentName(
      String value, String currentName, int otherStart, int otherEnd) {
    if (currentName == null || currentName.isBlank()) {
      return false;
    }
    int from = 0;
    int currentStart;
    while ((currentStart = value.indexOf(currentName, from)) >= 0) {
      if (currentStart > otherStart) {
        return false;
      }
      if (currentStart + currentName.length() >= otherEnd) {
        return true;
      }
      from = currentStart + 1;
    }
    return false;
  }

  private static List<WarningView> unavailable() {
    return List.of(new WarningView(DraftWarningCode.NAME_CHECK_UNAVAILABLE, null, null));
  }
}
