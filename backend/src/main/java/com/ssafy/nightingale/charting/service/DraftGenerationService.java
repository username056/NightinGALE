package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.GenerationOutcome;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.TemplateCatalog.FieldDefinition;
import com.ssafy.nightingale.charting.ai.FdarExtractionCommand;
import com.ssafy.nightingale.charting.ai.FdarExtractionException;
import com.ssafy.nightingale.charting.ai.FdarExtractionFailure;
import com.ssafy.nightingale.charting.ai.FdarExtractionResult;
import com.ssafy.nightingale.charting.ai.FdarExtractionService;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.charting.repository.DraftRepository;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 접수 한 건 → 초안 한 건(#320). 매칭(#322) → 이름 조회 → FDAR 추출(#319) → 저장 순서
 *
 * <ul>
 *   <li>트랜잭션 없음: EMR 조회·GMS 호출 동안 DB 커넥션 미점유. 저장만 {@link DraftGenerationWriter} 트랜잭션
 *   <li>새 초안 저장 뒤 {@link DraftReadyNotifier} 로 병동 알림(S15P31C101-593). 외부 트랜잭션 없이 부르는 전제(트랜잭션 안에서
 *       부르면 알림은 커밋 뒤로 미뤄짐)
 *   <li>REVIEW_REQUIRED: 마스킹할 환자를 모르므로 GMS 미호출, FDAR 전부 null 초안
 *   <li>이름·병동 명단 조회·GMS 실패: 매칭 결과는 그대로, FDAR 전부 null 초안. 결과·재시도 예약을 DB에 기록(#594)
 *   <li>AI 참고본이 빈 일시 실패는 재생성. 간호사 작성은 독립적이며 설정·검증·예상 밖 오류는 자동 재시도하지 않음
 *   <li>멱등: 사전 조회로 이미 있는 초안은 건너뜀(빠른 경로). 최종 보장은 uk_draft_capture
 *   <li>동시에 시작된 같은 접수 처리는 GMS 를 두 번 부를 수 있으나 저장은 하나만 성공
 *   <li>로그: captureId·결과 유형·HTTP 상태·처리시간·null 처리 필드만. 발화·이름·GMS 요청/응답 미기록
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftGenerationService {

  static final String OUTCOME_SUCCEEDED = "SUCCEEDED";
  static final String OUTCOME_SKIPPED_NO_MATCH = "SKIPPED_NO_MATCH";
  static final String OUTCOME_UNEXPECTED_ERROR = "UNEXPECTED_ERROR";

  private final CaptureRepository captureRepository;
  private final DraftRepository draftRepository;
  private final PatientMatcher patientMatcher;
  private final EmrPatientService emrPatientService;
  private final FdarExtractionService extractionService;
  private final DraftGenerationWriter writer;
  private final TemplateCatalog templateCatalog;
  private final DraftReadyNotifier readyNotifier;

  /**
   * @return 새로 만든 초안 ID. 이미 초안이 있거나 접수가 없으면 빈 값
   */
  public Optional<UUID> generate(UUID captureId) {
    long startedAt = System.nanoTime();
    if (draftRepository.findByCaptureId(captureId).isPresent()) {
      log.info("Draft generation skipped, draft exists: captureId={}", captureId);
      return Optional.empty();
    }
    Optional<Capture> found = captureRepository.findById(captureId);
    if (found.isEmpty()) {
      log.warn("Draft generation skipped, capture not found: captureId={}", captureId);
      return Optional.empty();
    }
    Capture capture = found.get();

    PatientMatch match = patientMatcher.match(capture);
    FdarExtractionResult extraction = FdarExtractionResult.empty();
    String outcome = OUTCOME_SKIPPED_NO_MATCH;
    Integer httpStatus = null;
    if (match.isMatched()) {
      try {
        MaskingNames names = maskingNames(match.emrPatientId());
        extraction =
            extractionService.extract(
                new FdarExtractionCommand(capture.getId(), names.patient(), names.others()));
        outcome = OUTCOME_SUCCEEDED;
      } catch (FdarExtractionException e) {
        outcome = e.getFailure().name();
        httpStatus = e.getHttpStatus();
      } catch (RuntimeException e) {
        // 예상 밖 예외도 매칭 결과는 남기고 빈 초안 저장. 메시지에 응답 본문이 섞일 수 있어 예외 종류만 기록
        outcome = OUTCOME_UNEXPECTED_ERROR;
        log.warn(
            "Draft extraction failed unexpectedly: captureId={}, error={}",
            captureId,
            e.getClass().getName());
      }
    }

    List<String> fieldKeys =
        templateCatalog.get(capture.getTemplateType()).fields().stream()
            .map(FieldDefinition::key)
            .toList();
    UUID draftId;
    try {
      draftId =
          writer.save(
              capture.getId(), match, extraction, fieldKeys, GenerationOutcome.valueOf(outcome));
    } catch (DataIntegrityViolationException e) {
      // 트랜잭션 밖에서 재조회: 실패한 트랜잭션 안에서는 PostgreSQL 이 조회도 막음
      if (draftRepository.findByCaptureId(captureId).isPresent()) {
        log.info("Draft generation lost race, draft exists: captureId={}", captureId);
        return Optional.empty();
      }
      throw e;
    }
    if (draftId == null) {
      log.info("Draft generation skipped, capture discarded (NOT_FALL): captureId={}", captureId);
      return Optional.empty();
    }
    // - 저장(Writer 트랜잭션) 커밋 뒤에만 도달. 경쟁에서 진 실행·저장 실패는 위에서 반환·예외로 빠짐
    readyNotifier.draftSaved(capture, match, draftId);
    log.info(
        "Draft generated: captureId={}, draftId={}, match={}, outcome={}, httpStatus={},"
            + " elapsedMs={}, nulledFields={}",
        captureId,
        draftId,
        match.status(),
        outcome,
        httpStatus,
        (System.nanoTime() - startedAt) / 1_000_000,
        extraction.nulledFields());
    return Optional.of(draftId);
  }

  /**
   * 마스킹 대상 이름. 매칭 환자 이름과 그 환자 병동의 다른 입원 환자 이름(메모리 명단)
   *
   * <ul>
   *   <li>매칭 환자 이름이나 병동 명단을 확보 못 하면 원문을 보내지 않도록 PRIVACY_CONTEXT_UNAVAILABLE
   *   <li>병동이 없는 환자(퇴원 등): 다른 환자 이름 없이 매칭 환자 이름만 사용
   *   <li>명단 중 이름 없는 환자는 건너뜀: 가릴 이름이 없을 뿐 추출 전체를 막을 이유 아님
   * </ul>
   */
  private MaskingNames maskingNames(String emrPatientId) {
    try {
      EmrPatient patient =
          emrPatientService
              .find(emrPatientId)
              .filter(found -> found.name() != null && !found.name().isBlank())
              .orElseThrow(
                  () ->
                      new FdarExtractionException(
                          FdarExtractionFailure.PRIVACY_CONTEXT_UNAVAILABLE));
      List<String> others =
          patient.wardId() == null
              ? List.of()
              : emrPatientService.listAdmitted(patient.wardId()).stream()
                  .filter(other -> !other.emrPatientId().equals(emrPatientId))
                  .map(EmrPatient::name)
                  .filter(name -> name != null && !name.isBlank())
                  .toList();
      return new MaskingNames(patient.name(), others);
    } catch (EmrUnavailableException e) {
      throw new FdarExtractionException(FdarExtractionFailure.PRIVACY_CONTEXT_UNAVAILABLE, null, e);
    }
  }

  /** 환자 교정 뒤 재생성도 현재 환자의 이름·병동으로 같은 마스킹·검증 경로를 사용한다. */
  FdarExtractionResult extract(UUID captureId, String patientId) {
    MaskingNames names = maskingNames(patientId);
    return extractionService.extract(
        new FdarExtractionCommand(captureId, names.patient(), names.others()));
  }

  private record MaskingNames(String patient, List<String> others) {}
}
