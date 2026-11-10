package com.ssafy.nightingale.pattern.service;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternOutcome;
import com.ssafy.nightingale.pattern.dto.PatternResult;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 판정 한 건을 받는 유일한 입구(BHV-02·03). 판정 모듈과 개발용 입구가 모두 {@link #accept} 를 불러, 시연에서 본 동작과 실제 동작이 같다.
 *
 * <p>판정에는 환자 ID 만 있으므로 EMR 명단에서 환자의 병동을 찾아 그 병동으로 보낸다. 명단에 없거나 퇴원한 환자는 보여 줄 카드가 없으니 버린다. 메모리를 먼저
 * 고치고 보낸다. 스냅샷은 seq 를 먼저 읽고 판정을 나중에 읽으므로, 보낸 뒤에 고치면 그 사이 스냅샷이 올라간 seq 와 바뀌기 전 판정을 같이 담고 웹은 그 메시지를
 * 이미 반영한 순번으로 보고 버린다(감시 상태 S15P31C101-372 와 같은 이유).
 *
 * <p>change 판정은 저장·전송 뒤 BEHAVIOR 경보로도 올린다({@link PatternAlertRaiser}). 경보는 잠금 밖에서 만든다. 경보 저장이 DB 를
 * 쓰는 동안 다른 판정을 막지 않으려는 것이다. {@code pattern.detected} 전송이 실패해도 경보는 다른 통로라 올린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PatternService {

  private final EmrPatientService emrPatientService;
  private final PatternStates states;
  private final RealtimePublisher realtimePublisher;
  private final PatternAlertRaiser alertRaiser;

  /**
   * 판정 한 건을 메모리에 두고 환자 병동에 {@code pattern.detected} 로 보낸다. change 면 BEHAVIOR 경보도 만든다.
   *
   * @return 받은 결과와 경보 결과. 버린 이유는 로그에도 남긴다
   */
  public PatternResult accept(PatternFinding finding) {
    Instant receivedAt = Instant.now();
    Optional<EmrPatient> patient;
    try {
      patient = emrPatientService.find(finding.emrPatientId());
    } catch (EmrUnavailableException e) {
      log.warn("pattern dropped: EMR unavailable, patient={}", finding.emrPatientId());
      return PatternResult.dropped(PatternOutcome.FAILED);
    }
    if (patient.isEmpty()) {
      log.warn("pattern dropped: unknown patient={}", finding.emrPatientId());
      return PatternResult.dropped(PatternOutcome.DROPPED_UNKNOWN_PATIENT);
    }
    EmrPatient p = patient.get();
    if (p.status() != EmrPatientStatus.ADMITTED || p.wardId() == null) {
      log.info("pattern dropped: not admitted, patient={}", finding.emrPatientId());
      return PatternResult.dropped(PatternOutcome.DROPPED_NOT_ADMITTED);
    }
    PatternOutcome outcome = storeAndSend(p.wardId(), finding, receivedAt);
    return new PatternResult(outcome, alertRaiser.raise(finding, p, receivedAt));
  }

  /** 저장과 전송 순서가 판정끼리 섞이지 않게 묶는다. EMR 조회와 경보는 밖에서 해 잠금을 오래 잡지 않는다 */
  private synchronized PatternOutcome storeAndSend(
      String wardCode, PatternFinding finding, Instant receivedAt) {
    states.put(wardCode, finding, LocalDate.ofInstant(receivedAt, PatternStates.HOSPITAL_ZONE));
    try {
      realtimePublisher.broadcast(wardCode, MessageTypes.PATTERN_DETECTED, finding);
      return PatternOutcome.PUBLISHED;
    } catch (RuntimeException e) {
      log.warn(
          "pattern.detected send failed ward={} patient={}", wardCode, finding.emrPatientId(), e);
      return PatternOutcome.STORED;
    }
  }
}
