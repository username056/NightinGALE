package com.ssafy.nightingale.charting.service;

import com.ssafy.nightingale.charting.ChartingMessageTypes;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.dto.BindingNeededMessage;
import com.ssafy.nightingale.charting.dto.DraftReadyMessage;
import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 초안 저장·환자 미정 초안의 환자 지정 뒤 병동 실시간 알림(S15P31C101-593)
 *
 * <ul>
 *   <li>MATCHED → {@code charting.draft.ready}: 환자 병동 + 접수 간호사 병동(같으면 한 번)
 *   <li>REVIEW_REQUIRED → {@code charting.binding.needed}: 접수 간호사 병동
 *   <li>환자 병동: EMR 입원 환자의 병동만. 조회 실패·퇴원·병동 없음이면 간호사 병동만
 *   <li>보장 범위: 새 초안을 저장한 실행에서만 병동마다 한 번 시도. 저장 직후 종료되거나 전송이 실패하면 유실되고 다시 보내지 않음 → 웹 미처리 목록 재조회·앱 접수
 *       초안 조회가 복구 경로
 *   <li>실패 격리: 병동 조회·병동별 전송 실패는 로그만. 한 병동이 실패해도 나머지 병동은 전송, 초안 저장 결과에 영향 없음
 *   <li>트랜잭션 안에서 부르면 커밋 뒤로 미룸(롤백이면 안 보냄). 지금 호출부({@link DraftGenerationService})는 트랜잭션 밖
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DraftReadyNotifier {

  private final EmrPatientService emrPatientService;
  private final RealtimePublisher realtimePublisher;

  /** 새 초안을 저장한 직후, 또는 환자 미정 초안에 환자를 지정한 직후 호출 */
  public void draftSaved(Capture capture, PatientMatch match, UUID draftId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              send(capture, match, draftId);
            }
          });
      return;
    }
    send(capture, match, draftId);
  }

  private void send(Capture capture, PatientMatch match, UUID draftId) {
    String type;
    Object payload;
    Set<String> wards = new LinkedHashSet<>();
    if (match.isMatched()) {
      type = ChartingMessageTypes.DRAFT_READY;
      payload = new DraftReadyMessage(draftId, match.emrPatientId());
      patientWard(match.emrPatientId(), draftId).ifPresent(wards::add);
    } else {
      type = ChartingMessageTypes.BINDING_NEEDED;
      payload = new BindingNeededMessage(capture.getId(), draftId);
    }
    if (hasText(capture.getWardId())) {
      wards.add(capture.getWardId());
    }
    if (wards.isEmpty()) {
      log.warn("draft realtime skipped, no ward draftId={} type={}", draftId, type);
      return;
    }
    for (String ward : wards) {
      try {
        realtimePublisher.broadcast(ward, type, payload);
      } catch (RuntimeException e) {
        // - 이 병동만 실패 처리하고 다음 병동은 계속 전송
        log.error("draft realtime failed draftId={} ward={} type={}", draftId, ward, type, e);
      }
    }
  }

  private Optional<String> patientWard(String emrPatientId, UUID draftId) {
    try {
      return emrPatientService
          .lookup(emrPatientId)
          .map(EmrPatientLookup::patient)
          .filter(patient -> patient.status() == EmrPatientStatus.ADMITTED)
          .map(EmrPatient::wardId)
          .filter(DraftReadyNotifier::hasText);
    } catch (RuntimeException e) {
      log.warn(
          "draft realtime patient ward lookup failed, nurse ward only draftId={} error={}",
          draftId,
          e.getClass().getName());
      return Optional.empty();
    }
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
