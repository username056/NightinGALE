package com.ssafy.nightingale.emr.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.dto.EmrRefreshResult;
import com.ssafy.nightingale.emr.dto.EmrRoster;
import com.ssafy.nightingale.patient.dto.PatientChangedPayload;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 병동 명단 캐시(EMR-02): 처음 요청 때 읽고, EMR 이 죽으면 마지막 명단을 stale 로 주고, 살아나면 다시 새 명단. 다시 읽기(EMR-03): 옛 명단과
 * 비교해 바뀐 환자만 patient.changed 로 알린다. Docker 불필요.
 */
class EmrPatientServiceTest {

  private static final String WARD = "ward-3";
  private static final Instant T0 = Instant.parse("2026-11-03T01:00:00Z");
  private static final Instant T1 = T0.plusSeconds(30);
  private static final Instant T2 = T1.plusSeconds(30);

  private final FakeEmr emr = new FakeEmr();
  private final RecordingPublisher publisher = new RecordingPublisher();
  private final EmrPatientService service = new EmrPatientService(emr, publisher);

  @Test
  void firstRequestReadsTheRosterAndLaterOnesUseTheCache() {
    emr.patients.add(patient("P-0001", 1));

    assertThat(service.listAdmitted(WARD))
        .extracting(EmrPatient::emrPatientId)
        .containsExactly("P-0001");
    emr.patients.add(patient("P-0002", 2));
    assertThat(service.listAdmitted(WARD)).hasSize(1);
    assertThat(emr.listCalls).isEqualTo(1);

    EmrRoster roster = service.roster(WARD);
    assertThat(roster.stale()).isFalse();
    assertThat(roster.fetchedAt()).isNotNull();
    assertThat(publisher.sent).as("처음 읽을 때는 비교할 옛 명단이 없어 알리지 않는다").isEmpty();
  }

  @Test
  void whenEmrIsDownTheLastRosterIsKeptAndMarkedStale() {
    emr.patients.add(patient("P-0001", 1));
    service.refresh(WARD, T0);

    emr.down = true;
    EmrRefreshResult result = service.refresh(WARD, T1);

    assertThat(result.changed()).isFalse();
    assertThat(result.roster().stale()).isTrue();
    assertThat(result.roster().fetchedAt()).as("마지막으로 성공한 시각을 유지한다").isEqualTo(T0);
    assertThat(service.listAdmitted(WARD))
        .extracting(EmrPatient::emrPatientId)
        .containsExactly("P-0001");
    assertThat(service.lookup("P-0001")).map(EmrPatientLookup::emrStale).contains(true);
    assertThat(publisher.sent).isEmpty();
  }

  @Test
  void whenEmrRecoversTheRosterIsFreshAgain() {
    emr.patients.add(patient("P-0001", 1));
    service.refresh(WARD, T0);
    emr.down = true;
    service.refresh(WARD, T1);

    emr.down = false;
    emr.patients.add(patient("P-0002", 2));
    EmrRefreshResult result = service.refresh(WARD, T2);

    assertThat(result.roster().stale()).isFalse();
    assertThat(result.roster().fetchedAt()).isEqualTo(T2);
    assertThat(result.roster().patients()).hasSize(2);
    assertThat(result.changedPatientIds()).as("죽어 있던 동안 바뀐 것을 그때 알린다").containsExactly("P-0002");
    assertThat(publisher.sent).hasSize(1);
  }

  @Test
  void aWardNeverReadWhileEmrIsDownCannotBeServed() {
    emr.down = true;

    assertThatThrownBy(() -> service.listAdmitted(WARD))
        .isInstanceOf(EmrUnavailableException.class);
    assertThatThrownBy(() -> service.refresh(WARD, T0)).isInstanceOf(EmrUnavailableException.class);
  }

  @Test
  void bedChangeIsReportedForThatPatientOnly() {
    emr.patients.add(patient("P-0001", 1));
    emr.patients.add(patient("P-0002", 2));
    service.refresh(WARD, T0);

    emr.patients.set(1, patient("P-0002", 3));
    EmrRefreshResult result = service.refresh(WARD, T1);

    assertThat(result.changedPatientIds()).containsExactly("P-0002");
    assertThat(publisher.sent).hasSize(1);
    RecordingPublisher.Sent sent = publisher.sent.getFirst();
    assertThat(sent.wardId()).isEqualTo(WARD);
    assertThat(sent.type()).isEqualTo(MessageTypes.PATIENT_CHANGED);
    assertThat(sent.payload())
        .isEqualTo(new PatientChangedPayload(List.of("P-0002"), EmrPatientService.REASON_EMR_SYNC));
  }

  @Test
  void admissionAndDischargeAreReportedTogether() {
    emr.patients.add(patient("P-0001", 1));
    emr.patients.add(patient("P-0002", 2));
    service.refresh(WARD, T0);

    emr.patients.removeFirst();
    emr.patients.add(patient("P-0003", 3));
    EmrRefreshResult result = service.refresh(WARD, T1);

    assertThat(result.changedPatientIds()).containsExactly("P-0003", "P-0001");
    assertThat(service.listAdmitted(WARD))
        .extracting(EmrPatient::emrPatientId)
        .containsExactly("P-0002", "P-0003");
  }

  @Test
  void unchangedRosterIsNotReported() {
    emr.patients.add(patient("P-0001", 1));
    service.refresh(WARD, T0);

    EmrRefreshResult result = service.refresh(WARD, T1);

    assertThat(result.changed()).isFalse();
    assertThat(result.roster().fetchedAt()).as("읽은 시각은 새로 적는다").isEqualTo(T1);
    assertThat(publisher.sent).isEmpty();
  }

  @Test
  void refreshAllReadsOnlyWardsAlreadyInMemory() {
    emr.patients.add(patient("P-0001", 1));
    emr.ward2Patients.add(patient("P-0201", 1, "ward-2"));
    service.refresh(WARD, T0);
    service.refresh("ward-2", T0);
    int before = emr.listCalls;

    emr.patients.set(0, patient("P-0001", 2));
    List<EmrRefreshResult> results = service.refreshAll(T1);

    assertThat(results).hasSize(2);
    assertThat(emr.listCalls).isEqualTo(before + 2);
    assertThat(results.stream().filter(EmrRefreshResult::changed))
        .singleElement()
        .satisfies(r -> assertThat(r.roster().wardId()).isEqualTo(WARD));
    assertThat(publisher.sent).hasSize(1);
    assertThat(service.refreshAll(T2)).allMatch(r -> !r.changed());
  }

  @Test
  void cachedRostersGiveOnlyWardsAlreadyInMemoryWithoutCallingEmr() {
    assertThat(service.cachedRosters()).isEmpty();
    emr.patients.add(patient("P-0001", 1));
    service.refresh(WARD, T0);
    int calls = emr.listCalls;

    assertThat(service.cachedRosters()).containsOnlyKeys(WARD);
    assertThat(service.cachedRosters().get(WARD))
        .extracting(EmrPatient::emrPatientId)
        .containsExactly("P-0001");
    assertThat(emr.listCalls).as("EMR 에 가지 않는다").isEqualTo(calls);

    emr.down = true;
    service.refresh(WARD, T1);
    assertThat(service.cachedRosters().get(WARD)).as("stale 명단도 그대로 준다").hasSize(1);
  }

  @Test
  void cacheMissAsksEmrOnceAndPutsAdmittedPatientsInTheirWardRoster() {
    emr.patients.add(patient("P-0001", 1));
    emr.ward2Patients.add(patient("P-0201", 1, "ward-2"));
    emr.discharged.add(discharged("P-0009"));

    // 아직 안 읽은 병동의 환자: 한 명 조회 뒤 그 병동 명단 전체를 읽어 캐시에 넣는다. 처음 읽기라 알리지 않는다
    assertThat(service.find("P-0201")).map(EmrPatient::emrPatientId).contains("P-0201");
    assertThat(emr.findCalls).isEqualTo(1);
    assertThat(emr.listCalls).isEqualTo(1);
    assertThat(service.roster("ward-2").patients()).hasSize(1);
    assertThat(service.find("P-0201")).isPresent();
    assertThat(emr.findCalls).as("두 번째는 캐시").isEqualTo(1);
    assertThat(publisher.sent).isEmpty();

    // 이미 읽은 병동에 새로 입원한 환자: 한 명만 그 명단에 끼워 넣고, 새로 알게 된 입원이라 알린다
    service.refresh(WARD, T0);
    emr.patients.add(patient("P-0002", 2));
    assertThat(service.find("P-0002")).isPresent();
    assertThat(emr.listCalls).isEqualTo(2);
    assertThat(service.listAdmitted(WARD))
        .extracting(EmrPatient::emrPatientId)
        .containsExactly("P-0001", "P-0002");
    assertThat(publisher.sent).hasSize(1);
    assertThat(publisher.sent.getFirst().payload())
        .isEqualTo(new PatientChangedPayload(List.of("P-0002"), EmrPatientService.REASON_EMR_SYNC));

    // 퇴원 환자: EMR 에 직접 묻고 명단에는 넣지 않는다
    assertThat(service.lookup("P-0009"))
        .hasValueSatisfying(
            lookup -> {
              assertThat(lookup.patient().status()).isEqualTo(EmrPatientStatus.DISCHARGED);
              assertThat(lookup.emrStale()).isFalse();
            });
    assertThat(service.listAdmitted(WARD)).hasSize(2);
    assertThat(service.find("P-0404")).isEmpty();
    assertThat(emr.listCalls).isEqualTo(2);
    assertThat(publisher.sent).hasSize(1);
  }

  @Test
  void unknownPatientWhileEmrIsDownIsUnavailableNotMissing() {
    emr.patients.add(patient("P-0001", 1));
    service.refresh(WARD, T0);
    emr.down = true;

    assertThat(service.find("P-0001")).isPresent();
    assertThatThrownBy(() -> service.find("P-0404")).isInstanceOf(EmrUnavailableException.class);
  }

  private static EmrPatient patient(String id, int bedNo) {
    return patient(id, bedNo, WARD);
  }

  private static EmrPatient discharged(String id) {
    EmrPatient p = patient(id, 9);
    return new EmrPatient(
        p.emrPatientId(),
        p.wardId(),
        p.name(),
        p.birthDate(),
        p.sex(),
        p.roomName(),
        p.bedNo(),
        p.fallHighRisk(),
        p.diagnosis(),
        p.admittedAt(),
        EmrPatientStatus.DISCHARGED,
        p.updatedAt());
  }

  private static EmrPatient patient(String id, int bedNo, String wardId) {
    return new EmrPatient(
        id,
        wardId,
        "환자 " + id,
        LocalDate.of(1941, 3, 2),
        "F",
        "305호",
        bedNo,
        bedNo % 2 == 1,
        "알츠하이머 치매",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        T0);
  }

  /** 가짜 Mock EMR. down 이면 모든 호출이 실패한다. */
  private static final class FakeEmr implements EmrPatientClient {
    final List<EmrPatient> patients = new ArrayList<>();
    final List<EmrPatient> ward2Patients = new ArrayList<>();
    final List<EmrPatient> discharged = new ArrayList<>();
    boolean down;
    int listCalls;
    int findCalls;

    @Override
    public List<EmrPatient> listAdmitted(String wardId) {
      listCalls++;
      if (down) {
        throw new EmrUnavailableException();
      }
      if (WARD.equals(wardId)) {
        return List.copyOf(patients);
      }
      return "ward-2".equals(wardId) ? List.copyOf(ward2Patients) : List.of();
    }

    @Override
    public Optional<EmrPatient> find(String emrPatientId) {
      findCalls++;
      if (down) {
        throw new EmrUnavailableException();
      }
      return List.of(patients, ward2Patients, discharged).stream()
          .flatMap(List::stream)
          .filter(p -> p.emrPatientId().equals(emrPatientId))
          .findFirst();
    }
  }

  /** 보낸 실시간 메시지를 모아 두는 가짜 통로. */
  private static final class RecordingPublisher implements RealtimePublisher {
    final List<Sent> sent = new ArrayList<>();

    @Override
    public void broadcast(String wardId, String type, Object payload) {
      sent.add(new Sent(wardId, type, payload));
    }

    @Override
    public long currentSeq(String wardId) {
      return sent.size();
    }

    record Sent(String wardId, String type, Object payload) {}
  }
}
