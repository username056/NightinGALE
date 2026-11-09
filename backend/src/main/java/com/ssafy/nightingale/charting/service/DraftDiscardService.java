package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.DraftStatus;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.Draft;
import com.ssafy.nightingale.charting.domain.DraftField;
import com.ssafy.nightingale.charting.dto.DraftDiscardResponse;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldEvidenceRepository;
import com.ssafy.nightingale.charting.repository.DraftFieldRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 확정 전 초안·STT·접수를 삭제하고 음성 자산 감사 행만 남긴다. */
@Service
@RequiredArgsConstructor
public class DraftDiscardService {

  private final DraftRepository draftRepository;
  private final CaptureRepository captureRepository;
  private final DraftFieldRepository draftFieldRepository;
  private final DraftFieldEvidenceRepository evidenceRepository;
  private final UtteranceRepository utteranceRepository;
  private final CaptureCandidateTagRepository candidateTagRepository;
  private final AudioAssetRepository audioAssetRepository;
  private final ApplicationEventPublisher eventPublisher;

  @Transactional
  public DraftDiscardResponse discard(UUID draftId, int expectedVersion, String discardedBy) {
    Draft draft =
        draftRepository
            .lockById(draftId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    if (draft.getStatus() != DraftStatus.DRAFT) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_EDITABLE);
    }
    if (draft.getVersion() != expectedVersion) {
      throw new BusinessException(
          ErrorCode.CHARTING_DRAFT_VERSION_CONFLICT,
          Map.of("expectedVersion", expectedVersion, "currentVersion", draft.getVersion()));
    }

    Capture capture =
        captureRepository
            .findById(draft.getCaptureId())
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    if (capture.getTemplateType() == TemplateType.FALL_FOLLOWUP) {
      throw new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_DISCARDABLE);
    }
    AudioAsset audio =
        audioAssetRepository
            .findById(capture.getAudioAssetId())
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    Instant now = Instant.now();
    UUID captureId = capture.getId();
    UUID audioAssetId = audio.getId();
    String emrPatientId = draft.getEmrPatientId();
    String captureWardId = capture.getWardId();
    List<UUID> fieldIds =
        draftFieldRepository.findByDraftId(draftId).stream().map(DraftField::getId).toList();
    if (!fieldIds.isEmpty()) {
      evidenceRepository.deleteByDraftFieldIdIn(fieldIds);
    }
    draftFieldRepository.deleteByDraftId(draftId);
    draftRepository.delete(draft);
    draftRepository.flush();
    utteranceRepository.deleteByCaptureId(captureId);
    candidateTagRepository.deleteByCaptureId(captureId);
    captureRepository.delete(capture);
    captureRepository.flush();
    audio.markDeleted(now, discardedBy);
    audioAssetRepository.flush();

    eventPublisher.publishEvent(
        new DraftDiscardedEvent(draftId, audioAssetId, emrPatientId, captureWardId, now));
    return new DraftDiscardResponse(draftId, now);
  }
}
