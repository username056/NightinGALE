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
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 확정 전 초안·STT·접수를 삭제하고 음성 자산 감사 행만 남긴다.
 *
 * <ul>
 *   <li>간호사 폐기({@link #discard}): 초안만 지우고 연결 경보는 바꾸지 않는다
 *   <li>오경보 정리({@link #discardFollowupsOf}): 낙상 경보가 낙상 아님으로 닫힐 때 그 경보의 후속 기록을 같은 트랜잭션에서 지운다
 * </ul>
 */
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
    Instant now = Instant.now();
    remove(draft, discardedBy, now);
    return new DraftDiscardResponse(draftId, now);
  }

  /**
   * 낙상 경보가 낙상 아님(NOT_FALL)으로 닫힐 때 그 경보의 후속 기록을 모두 지운다. 경보 확인 트랜잭션에 묶여 경보 종료와 함께 커밋된다
   *
   * <ul>
   *   <li>잠금 순서는 경보(확인 UPDATE) → 초안. 후속 초안 확정·초안 생성도 경보를 먼저 잠가 교착이 없다
   *   <li>확정된 초안은 남긴다. 정상 흐름에서는 확정하면 경보가 FALL 로 닫혀 생기지 않는다
   *   <li>아직 초안이 없는 접수(AI 생성 중)는 접수만 지운다. 생성은 저장할 때 경보를 다시 보고 멈춘다
   * </ul>
   *
   * @return 지운 후속 기록 수
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public int discardFollowupsOf(UUID alertId, String discardedBy) {
    Instant now = Instant.now();
    int removed = 0;
    for (Capture capture :
        captureRepository.findByAlertIdAndTemplateType(alertId, TemplateType.FALL_FOLLOWUP)) {
      Optional<UUID> draftId = draftRepository.findByCaptureId(capture.getId()).map(Draft::getId);
      if (draftId.isEmpty()) {
        if (removeCapture(capture.getId(), discardedBy, now)) {
          removed++;
        }
        continue;
      }
      // 간호사가 동시에 폐기했으면 비어 있다
      Draft draft = draftRepository.lockById(draftId.get()).orElse(null);
      if (draft == null || draft.getStatus() != DraftStatus.DRAFT) {
        continue;
      }
      remove(draft, discardedBy, now);
      removed++;
    }
    return removed;
  }

  /** 초안을 만들기 전에 경보가 낙상 아님으로 닫힌 후속 접수를 지운다. 초안 생성 저장 트랜잭션에 묶인다 */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean discardCapture(UUID captureId, String discardedBy) {
    return removeCapture(captureId, discardedBy, Instant.now());
  }

  private void remove(Draft draft, String discardedBy, Instant now) {
    UUID draftId = draft.getId();
    Capture capture =
        captureRepository
            .findById(draft.getCaptureId())
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_DRAFT_NOT_FOUND));
    AudioAsset audio =
        audioAssetRepository
            .findById(capture.getAudioAssetId())
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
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
  }

  /** 초안 없는 접수를 지운다. 음성 객체는 삭제 회수기가 지운다(DELETED·object_deleted_at 없음) */
  private boolean removeCapture(UUID captureId, String discardedBy, Instant now) {
    Capture capture = captureRepository.findById(captureId).orElse(null);
    if (capture == null) {
      return false;
    }
    UUID audioAssetId = capture.getAudioAssetId();
    utteranceRepository.deleteByCaptureId(captureId);
    candidateTagRepository.deleteByCaptureId(captureId);
    if (captureRepository.deleteCapture(captureId) == 0) {
      return false;
    }
    audioAssetRepository.findById(audioAssetId).ifPresent(a -> a.markDeleted(now, discardedBy));
    audioAssetRepository.flush();
    return true;
  }
}
