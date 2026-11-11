package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.dto.DraftConfirmResponse;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertView;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 외부 조회가 필요한 친절한 사전 검사를 마친 뒤 짧은 Writer 트랜잭션으로 초안을 확정한다. */
@Service
@RequiredArgsConstructor
public class DraftConfirmService {

  private final DraftRepository draftRepository;
  private final CaptureRepository captureRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final TemplateCatalog templateCatalog;
  private final AlertService alertService;
  private final DraftConfirmWriter writer;

  public DraftConfirmResponse confirm(UUID draftId, int expectedVersion, String confirmedBy) {
    Draft draft = draft(draftId);
    Capture capture = capture(draft);
    if (draft.getStatus() != DraftStatus.DRAFT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    }
    if (draft.getVersion() != expectedVersion) {
      throw versionConflict(expectedVersion, draft.getVersion());
    }
    if (draft.getPatientMatchStatus() == PatientMatchStatus.REVIEW_REQUIRED) {
      throw new BusinessException(ErrorCode.CHARTING_PATIENT_NOT_ASSIGNED);
    }
    requireFields(draft, capture);
    if (capture.getTemplateType() == TemplateType.FALL_FOLLOWUP) {
      validateAlert(capture.getAlertId(), draft.getEmrPatientId());
    }
    return writer.confirm(draftId, expectedVersion, confirmedBy);
  }

  private void requireFields(Draft draft, Capture capture) {
    Map<String, String> values = new HashMap<>();
    for (DraftField field : draftFieldRepository.findByDraftId(draft.getId())) {
      values.put(field.getFieldKey(), field.getValue());
    }
    boolean missing =
        templateCatalog.get(capture.getTemplateType()).fields().stream()
            .filter(TemplateCatalog.FieldDefinition::required)
            .anyMatch(
                definition -> {
                  String value = values.get(definition.key());
                  return value == null || value.isBlank();
                });
    if (missing) {
      throw new BusinessException(ErrorCode.CHARTING_FOCUS_REQUIRED);
    }
  }

  private void validateAlert(UUID alertId, String draftPatientId) {
    AlertView alert =
        alertService
            .find(alertId)
            .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    if (!alert.fallType()) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_FALL_TYPE);
    }
    if (alert.emrPatientId() != null && !alert.emrPatientId().equals(draftPatientId)) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_PATIENT_MISMATCH);
    }
    // 현장 앱은 경보를 확정하지 않고 구술만 자동 연결한다(OPEN 허용). 최종 FALL 전이는
    // DraftConfirmWriter 가 초안 확정과 같은 트랜잭션에서 조건부 UPDATE 로 한다
    if (alert.result() == ConfirmResult.NOT_FALL) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_FALL);
    }
  }

  private Draft draft(UUID draftId) {
    return draftRepository
        .findById(draftId)
        .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
  }

  private Capture capture(Draft draft) {
    return captureRepository
        .findById(draft.getCaptureId())
        .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
  }

  static BusinessException versionConflict(int expectedVersion, int currentVersion) {
    return new BusinessException(
        ErrorCode.CHARTING_DRAFT_VERSION_CONFLICT,
        Map.of("expectedVersion", expectedVersion, "currentVersion", currentVersion));
  }
}
