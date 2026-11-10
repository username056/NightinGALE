package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.dto.DraftConfirmResponse;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.CloseOutcome;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 초안 확정과 낙상 경보 종료를 한 트랜잭션에 묶는 Writer. */
@Service
@RequiredArgsConstructor
public class DraftConfirmWriter {

  private final DraftRepository draftRepository;
  private final CaptureRepository captureRepository;
  private final AlertService alertService;
  private final ApplicationEventPublisher eventPublisher;

  @Transactional
  public DraftConfirmResponse confirm(UUID draftId, int expectedVersion, String confirmedBy) {
    int updated =
        draftRepository.confirmIfDraft(
            draftId,
            expectedVersion,
            confirmedBy,
            Instant.now(),
            DraftStatus.DRAFT,
            DraftStatus.CONFIRMED,
            PatientMatchStatus.MATCHED);
    if (updated == 0) {
      throwConfirmConflict(draftId, expectedVersion);
    }

    Draft confirmed = draft(draftId);
    Capture capture = capture(confirmed);
    if (capture.getTemplateType() == TemplateType.FALL_FOLLOWUP) {
      mapCloseOutcome(
          alertService.closeForFollowup(capture.getAlertId(), confirmed.getEmrPatientId()));
    }
    eventPublisher.publishEvent(new DraftConfirmedEvent(draftId));
    return new DraftConfirmResponse(
        confirmed.getId(),
        confirmed.getStatus(),
        confirmed.getConfirmedAt(),
        confirmed.getConfirmedBy());
  }

  private void throwConfirmConflict(UUID draftId, int expectedVersion) {
    Draft latest = draft(draftId);
    if (latest.getStatus() != DraftStatus.DRAFT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    }
    if (latest.getPatientMatchStatus() == PatientMatchStatus.REVIEW_REQUIRED) {
      throw new BusinessException(ErrorCode.CHARTING_PATIENT_NOT_ASSIGNED);
    }
    throw DraftConfirmService.versionConflict(expectedVersion, latest.getVersion());
  }

  private static void mapCloseOutcome(CloseOutcome outcome) {
    switch (outcome) {
      case CLOSED_NOW, ALREADY_CLOSED -> {
        return;
      }
      case NOT_FOUND -> throw new BusinessException(ErrorCode.ALERT_NOT_FOUND);
      case PATIENT_MISMATCH ->
          throw new BusinessException(ErrorCode.CHARTING_ALERT_PATIENT_MISMATCH);
      case NOT_FALL -> throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_FALL);
      case NOT_CONFIRMED -> throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_CONFIRMED);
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
}
