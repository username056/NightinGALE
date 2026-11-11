package com.ssafy.nightingale.pattern.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternLevel;
import com.ssafy.nightingale.pattern.dto.PatternOutcome;
import com.ssafy.nightingale.pattern.dto.PatternQuality;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * 판정 한 건 받기: 환자 병동으로 전송, 버리는 규칙, 저장 뒤 전송 순서, 전송 실패. 변화(change) 판정도 카드 문구만 보내고 경보는 만들지 않는다(경보 모듈을
 * 부르지 않으므로 여기에는 경보 의존성이 없다). Docker 불필요.
 */
class PatternServiceTest {

  private final EmrPatientService emr = mock(EmrPatientService.class);
  private final RealtimePublisher publisher = mock(RealtimePublisher.class);
  private final PatternStates states = new PatternStates();
  private final PatternService service = new PatternService(emr, states, publisher);

  @Test
  void anAdmittedPatientsFindingIsStoredThenSentToTheirWard() {
    PatternFinding finding = finding("P-1");
    given(emr.find("P-1"))
        .willReturn(Optional.of(patient("P-1", "ward-3", EmrPatientStatus.ADMITTED)));
    AtomicBoolean storedBeforeSend = new AtomicBoolean();
    willAnswer(
            inv -> {
              storedBeforeSend.set(states.byWard("ward-3").contains(finding));
              return null;
            })
        .given(publisher)
        .broadcast(anyString(), anyString(), any());

    assertThat(service.accept(finding)).isEqualTo(PatternOutcome.PUBLISHED);

    then(publisher).should().broadcast("ward-3", MessageTypes.PATTERN_DETECTED, finding);
    then(publisher).shouldHaveNoMoreInteractions();
    assertThat(storedBeforeSend).as("스냅샷이 올라간 seq 와 옛 판정을 같이 담지 않게 저장 먼저").isTrue();
  }

  @Test
  void unknownPatientsAreDroppedWithoutSending() {
    given(emr.find("P-404")).willReturn(Optional.empty());

    assertThat(service.accept(finding("P-404"))).isEqualTo(PatternOutcome.DROPPED_UNKNOWN_PATIENT);

    then(publisher).should(never()).broadcast(anyString(), anyString(), any());
  }

  @Test
  void dischargedPatientsHaveNoCardToShow() {
    given(emr.find("P-2"))
        .willReturn(Optional.of(patient("P-2", "ward-3", EmrPatientStatus.DISCHARGED)));

    assertThat(service.accept(finding("P-2"))).isEqualTo(PatternOutcome.DROPPED_NOT_ADMITTED);

    then(publisher).should(never()).broadcast(anyString(), anyString(), any());
    assertThat(states.byWard("ward-3")).isEmpty();
  }

  @Test
  void whenEmrIsDownTheWardIsUnknown() {
    given(emr.find("P-3")).willThrow(new EmrUnavailableException());

    assertThat(service.accept(finding("P-3"))).isEqualTo(PatternOutcome.FAILED);

    then(publisher).should(never()).broadcast(anyString(), anyString(), any());
  }

  @Test
  void aFailedSendStillLeavesTheFindingForTheSnapshot() {
    PatternFinding finding = finding("P-4");
    given(emr.find("P-4"))
        .willReturn(Optional.of(patient("P-4", "ward-3", EmrPatientStatus.ADMITTED)));
    willThrow(new IllegalStateException("boom"))
        .given(publisher)
        .broadcast(anyString(), anyString(), any());

    assertThat(service.accept(finding)).isEqualTo(PatternOutcome.STORED);

    assertThat(states.byWard("ward-3")).containsExactly(finding);
  }

  private static PatternFinding finding(String patient) {
    LocalDate today = LocalDate.now(PatternStates.HOSPITAL_ZONE);
    return new PatternFinding(
        patient,
        "f-" + patient,
        PatternItem.GAIT_SPEED,
        PatternLevel.CHANGE,
        0.92,
        0.71,
        "m/s",
        today.minusDays(3),
        3,
        PatternQuality.OK,
        today.minusDays(1),
        "보행 속도 0.92 → 0.71 m/s, 3일째",
        false);
  }

  private static EmrPatient patient(String id, String ward, EmrPatientStatus status) {
    return new EmrPatient(
        id,
        ward,
        "환자",
        LocalDate.of(1940, 1, 1),
        "F",
        "305호",
        1,
        false,
        "진단",
        LocalDate.of(2026, 10, 1),
        status,
        Instant.now());
  }
}
