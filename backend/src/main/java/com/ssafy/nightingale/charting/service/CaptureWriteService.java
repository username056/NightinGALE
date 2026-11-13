package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.domain.Utterance;
import com.ssafy.nightingale.charting.domain.Visit;
import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.dto.UtteranceDto;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.UtteranceRepository;
import com.ssafy.nightingale.charting.repository.VisitRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.safety.AlertView;
import com.ssafy.nightingale.safety.ConfirmResult;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Capture 한 건을 검증하고 저장한다. {@link CaptureService} 만 부른다.
 *
 * <ul>
 *   <li>항상 새 트랜잭션({@code REQUIRES_NEW})으로 따로 커밋한다. 유일성 충돌로 롤백돼도 바깥 {@link CaptureService} 가 트랜잭션
 *       밖에서 기존 접수를 다시 조회할 수 있어야 한다(같은 트랜잭션에 합류하면 rollback-only 가 되고, PostgreSQL 은 실패한 트랜잭션에서 조회도
 *       막는다)
 *   <li>Capture·후보 태그·발화는 함께 커밋되거나 함께 롤백된다
 *   <li>동시 요청의 최종 보장은 DB 유일성(uk_capture_staff_client, uk_capture_audio_asset)이다. 여기의 사전 조회는 빠른 409
 *       용이다
 *   <li>접수 이벤트는 트랜잭션 안에서 발행해 커밋된 경우에만 AFTER_COMMIT 리스너가 받는다
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class CaptureWriteService {

  private final AudioAssetRepository audioAssetRepository;
  private final CaptureRepository captureRepository;
  private final CaptureCandidateTagRepository candidateTagRepository;
  private final UtteranceRepository utteranceRepository;
  private final AlertService alertService;
  private final VisitRepository visitRepository;
  private final ApplicationEventPublisher eventPublisher;

  /** 경보 발생(태그·게이트웨이 시계)과 방문 종료(폰 시계)를 비교할 때의 여유 */
  static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(2);

  /**
   * 새 Capture 를 만든다.
   *
   * @param wardId 접수 간호사 병동(JWT). 없으면 null
   * @return 새 접수 ID
   * @throws BusinessException 음성이 없으면 404, 다른 직원 음성이면 403, READY 가 아니거나 이미 다른 접수에 쓰였으면 409, 발화가 음성
   *     길이를 넘으면 400, 경보가 없으면 404, 낙상 경보가 아니거나 낙상 아님으로 확인됐거나 환자 미확인 경보의 태그가 후보에 없으면 409
   * @throws org.springframework.dao.DataIntegrityViolationException 동시 요청이 먼저 같은 키나 음성으로 커밋한 경우
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public UUID create(String staffId, String wardId, CaptureCreateRequest request) {
    AudioAsset audio = usableAudio(staffId, request.audio().audioAssetId());
    requireWithinAudio(request.utterances(), audio.getDurationMs());
    // 낙상에 대응한 방문의 구술이 아니거나 이미 후속 기록이 붙은 경보면 이번 구술은 일반 기록(ROUNDING)으로 받는다
    boolean followup =
        request.alertId() != null
            && attachFollowup(
                request.alertId(), request.candidateTagIds(), staffId, request.visitId());

    // 먼저 flush 해서 유일성 충돌을 후보·발화 insert 전에 드러낸다
    Capture capture =
        captureRepository.saveAndFlush(
            Capture.record(
                staffId,
                request.clientCaptureId(),
                audio.getId(),
                followup ? TemplateType.FALL_FOLLOWUP : TemplateType.ROUNDING,
                request.capturedAt(),
                followup ? request.alertId() : null,
                wardId));
    candidateTagRepository.saveAll(candidatesOf(capture.getId(), request.candidateTagIds()));
    utteranceRepository.saveAll(utterancesOf(capture.getId(), request.utterances()));
    utteranceRepository.flush();

    eventPublisher.publishEvent(new CaptureAcceptedEvent(capture.getId()));
    return capture.getId();
  }

  /**
   * 낙상 후속 기록 대상 경보 검사. 경보 행을 잠근 뒤 판단해 같은 경보에 동시에 들어온 접수 중 하나만 후속 기록이 된다
   *
   * <ul>
   *   <li>낙상 계열(FALL·FALL_SUSPECT)이 아니면 409. 이상행동·이탈 접근 경보에 낙상 기록이 붙으면 확정 때 결과가 FALL 이 된다
   *   <li>NOT_FALL 경보면 409. 확정할 수 없는 초안이 남는다
   *   <li>환자 미확인 경보는 환자로 맞출 수 없어 태그로 맞춘다. 후보 태그에 경보 태그가 없으면 409
   *   <li>현장 확인 전(OPEN) 경보는 받는다. 확인보다 구술이 먼저일 수 있다
   *   <li>낙상에 대응한 방문의 녹음이 아니면 false({@link #respondedInVisit}): 경보가 열려 있다고 몇 시간 뒤 다른 방문 구술이 붙지 않게
   *   <li>이미 후속 접수가 있으면 false: 이번 구술은 그 경보와 무관한 다음 방문(라운딩)으로 본다. 후속 초안을 폐기하면 접수가 지워져 다음 구술이 다시 붙는다
   * </ul>
   *
   * @return 이 접수를 그 경보의 후속 기록으로 저장할지
   */
  private boolean attachFollowup(
      UUID alertId, List<String> candidateTagIds, String staffId, UUID visitId) {
    AlertView alert =
        alertService
            .lockForFollowup(alertId)
            .orElseThrow(() -> new BusinessException(ErrorCode.ALERT_NOT_FOUND));
    if (!alert.fallType()) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_FALL_TYPE);
    }
    if (alert.result() == ConfirmResult.NOT_FALL) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_NOT_FALL);
    }
    if (alert.emrPatientId() == null
        && (alert.tagId() == null || !candidateTagIds.contains(alert.tagId()))) {
      throw new BusinessException(ErrorCode.CHARTING_ALERT_TAG_MISMATCH);
    }
    if (!respondedInVisit(alert, staffId, visitId)) {
      return false;
    }
    return !captureRepository.existsByAlertIdAndTemplateType(alertId, TemplateType.FALL_FOLLOWUP);
  }

  /**
   * 이 구술의 방문이 낙상에 대응한 방문인지. 둘 중 하나면 그렇다
   *
   * <ul>
   *   <li>낙상 순간 곁에 있던 방문: 낙상 전에 시작했고 낙상 때 아직 끝나지 않음(시계 차이 {@link #CLOCK_TOLERANCE} 감안)
   *   <li>낙상 뒤 그 환자(환자 미확인 경보면 태그)에게 처음 온 방문. 그 사이 다른 방문이 먼저 왔으면 아니다
   * </ul>
   *
   * <p>방문 ID 가 없거나(구 버전 앱), 없는 방문이거나, 이 간호사의 방문이 아니거나, 경보와 다른 대상이면 아니다
   */
  private boolean respondedInVisit(AlertView alert, String staffId, UUID visitId) {
    if (visitId == null) {
      return false;
    }
    Visit visit =
        visitRepository.findById(visitId).filter(v -> v.getStaffId().equals(staffId)).orElse(null);
    if (visit == null || !sameTarget(alert, visit)) {
      return false;
    }
    Instant occurredAt = alert.occurredAt();
    if (!visit.getStartedAt().isAfter(occurredAt)) {
      return visit.getEndedAt() == null
          || !visit.getEndedAt().isBefore(occurredAt.minus(CLOCK_TOLERANCE));
    }
    return !visitRepository.existsOtherStartedBetween(
        visit.getId(), alert.emrPatientId(), alert.tagId(), occurredAt, visit.getStartedAt());
  }

  /** 둘 다 환자를 알면 환자로, 한쪽이라도 모르면 태그로(앱 FollowupAlertMatcher 와 같은 규칙) */
  private static boolean sameTarget(AlertView alert, Visit visit) {
    if (alert.emrPatientId() != null && visit.getEmrPatientId() != null) {
      return alert.emrPatientId().equals(visit.getEmrPatientId());
    }
    return alert.tagId() != null && alert.tagId().equals(visit.getTagId());
  }

  /** 404 → 403 → 409(폐기됨) → 409(READY 아님) → 409(이미 사용) 순서로 판정한다. */
  private AudioAsset usableAudio(String staffId, UUID audioAssetId) {
    AudioAsset audio =
        audioAssetRepository
            .findById(audioAssetId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_FOUND));
    if (!audio.getOwnerStaffId().equals(staffId)) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_OWNED);
    }
    if (audio.getStatus() == AudioAssetStatus.DELETED) {
      throw new BusinessException(
          audio.isUnusedExpired()
              ? ErrorCode.CHARTING_AUDIO_EXPIRED
              : ErrorCode.CHARTING_AUDIO_DELETED);
    }
    // READY 면 길이가 있다(ck_audio_asset_ready_duration). null 은 방어용으로 READY 아님과 같이 본다
    if (audio.getStatus() != AudioAssetStatus.READY || audio.getDurationMs() == null) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_READY);
    }
    if (captureRepository.existsByAudioAssetId(audio.getId())) {
      throw new BusinessException(ErrorCode.CHARTING_AUDIO_ALREADY_USED);
    }
    return audio;
  }

  private static void requireWithinAudio(List<UtteranceDto> utterances, long durationMs) {
    for (UtteranceDto utterance : utterances) {
      if (utterance.endMs() > durationMs) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("sequence", utterance.sequence());
        detail.put("endMs", utterance.endMs());
        detail.put("durationMs", durationMs);
        throw new BusinessException(ErrorCode.CHARTING_UTTERANCE_OUT_OF_AUDIO, detail);
      }
    }
  }

  /** 요청 배열 순서가 가까운 순서다. 1 부터 매기고, 등록되지 않은 태그도 그대로 둔다(#322 가 판단). */
  private static List<CaptureCandidateTag> candidatesOf(UUID captureId, List<String> tagIds) {
    List<CaptureCandidateTag> candidates = new ArrayList<>(tagIds.size());
    for (int index = 0; index < tagIds.size(); index++) {
      candidates.add(CaptureCandidateTag.candidate(captureId, index + 1, tagIds.get(index)));
    }
    return candidates;
  }

  private static List<Utterance> utterancesOf(UUID captureId, List<UtteranceDto> utterances) {
    return utterances.stream()
        .map(
            u ->
                Utterance.transcribed(
                    captureId,
                    u.sequence(),
                    u.speakerLabel(),
                    u.speaker(),
                    u.text(),
                    u.startMs(),
                    u.endMs(),
                    u.confidence()))
        .toList();
  }
}
