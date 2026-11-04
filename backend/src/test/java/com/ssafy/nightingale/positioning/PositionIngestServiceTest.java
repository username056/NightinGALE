package com.ssafy.nightingale.positioning;

import static com.ssafy.nightingale.positioning.PositionTestSupport.MEASURED_AT_MS;
import static com.ssafy.nightingale.positioning.PositionTestSupport.report;
import static com.ssafy.nightingale.positioning.PositionTestSupport.valid;
import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.dto.DeviceRegisterRequest;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 계산된 위치 한 건을 받으면 태그 장치의 병동으로 {@code position.updated} 를 보내고, 연결된 환자를 붙이고, 장치 수신 시각을 기록한다. 간호사
 * 폰·모르는 태그·오래된 측정은 버리고, 같은 태그는 500ms 에 한 번만 보내되 상태·구역이 바뀌면 바로 보낸다. 시각은 직접 넣고, 스케줄러가 쓰는 빈과 따로 만든
 * 서비스로 보낸 메시지를 모은다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class PositionIngestServiceTest {

  @Autowired private DeviceService deviceService;
  @Autowired private WardService wardService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private PositionIngestService ingestBean;
  @Autowired private LivePositions livePositionsBean;

  private final Recorder recorder = new Recorder();
  private final LivePositions livePositions = new LivePositions();
  private PositionIngestService service;

  @BeforeEach
  void setUp() {
    service =
        new PositionIngestService(
            deviceService,
            wardService,
            patientLinkService,
            livePositions,
            recorder,
            PositionTestSupport.props(null));
  }

  @Test
  void positionOfAWard3TagIsSentToWard3WithTheLinkedPatient() {
    Device tag = newTag("ward-3");
    Instant t0 = Instant.now();

    IngestOutcome first =
        service.accept(valid(tag.getCode(), 3.12, 1.80, "corridor", MEASURED_AT_MS), t0, false);

    assertThat(first).isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(recorder.sent)
        .singleElement()
        .satisfies(
            s -> {
              assertThat(s.wardId()).isEqualTo("ward-3");
              assertThat(s.type()).isEqualTo(MessageTypes.POSITION_UPDATED);
            });
    PositionUpdated sent = recorder.positionsFor(tag.getCode()).getFirst();
    assertThat(sent.emrPatientId()).as("연결 전에는 환자 없음").isNull();
    assertThat(sent.x()).isEqualTo(3.12);
    assertThat(sent.y()).isEqualTo(1.80);
    assertThat(sent.zoneId()).isEqualTo("corridor");
    assertThat(sent.state()).isEqualTo(PositionState.VALID);
    assertThat(sent.measuredAt()).isEqualTo(Instant.ofEpochMilli(MEASURED_AT_MS));
    assertThat(sent.replay()).isFalse();
    assertThat(livePositions.byWard("ward-3")).contains(sent);

    String patient = "P-" + UUID.randomUUID().toString().substring(0, 8);
    patientLinkService.link(tag.getCode(), patient);
    // 1초 동기화(PatientLinkSync)가 하는 일을 직접 부른다. 스케줄러 연결은 linkChangesArePickedUpByTheOneSecondSync
    service.syncPatientLinks(Instant.now());
    assertThat(recorder.positionsFor(tag.getCode()))
        .as("연결되면 다음 위치를 기다리지 않고 환자가 붙은 위치를 한 번 보낸다")
        .hasSize(2);
    assertThat(recorder.positionsFor(tag.getCode()).getLast().emrPatientId()).isEqualTo(patient);
    assertThat(recorder.positionsFor(tag.getCode()).getLast().x()).isEqualTo(3.12);

    service.accept(
        valid(tag.getCode(), 3.20, 1.85, "corridor", MEASURED_AT_MS + 200),
        t0.plusMillis(600),
        false);

    assertThat(recorder.positionsFor(tag.getCode())).hasSize(3);
    assertThat(recorder.positionsFor(tag.getCode()).getLast().emrPatientId()).isEqualTo(patient);
    assertThat(livePositions.lastOfPatient(patient)).map(PositionUpdated::x).contains(3.20);
  }

  @Test
  void linkChangesArePickedUpByTheOneSecondSync() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    String patient = "P-" + UUID.randomUUID().toString().substring(0, 8);

    ingestBean.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS), Instant.now(), false);
    assertThat(livePositionsBean.lastOf(code)).map(PositionUpdated::emrPatientId).isEmpty();

    patientLinkService.link(code, patient);
    ingestBean.syncPatientLinks(Instant.now());
    assertThat(livePositionsBean.lastOf(code))
        .as("연결 커밋 뒤 1초 동기화가 메모리 위치의 환자를 바꾼다")
        .map(PositionUpdated::emrPatientId)
        .contains(patient);
    assertThat(livePositionsBean.lastOfPatient(patient)).isPresent();

    patientLinkService.unlink(code);
    ingestBean.syncPatientLinks(Instant.now());
    assertThat(livePositionsBean.lastOf(code)).map(PositionUpdated::emrPatientId).isEmpty();
    assertThat(livePositionsBean.lastOfPatient(patient)).isEmpty();

    // 캐시도 맞춰져서 다음 위치는 DB 를 다시 묻지 않아도 환자 없이 나간다
    ingestBean.accept(valid(code, 2, 2, "corridor", MEASURED_AT_MS + 1), Instant.now(), false);
    assertThat(livePositionsBean.lastOf(code)).map(PositionUpdated::emrPatientId).isEmpty();
  }

  @Test
  void receivingAPositionRecordsThatTheTagIsAlive() {
    Device tag = newTag("ward-3");
    // DB 는 마이크로초까지만 저장하고 그 아래는 반올림한다. 나노초가 있는 시각을 그대로 넣으면 비교가 끝자리에 따라 어긋나므로 먼저 맞춘다
    Instant t0 = Instant.now().truncatedTo(ChronoUnit.MICROS);

    service.accept(valid(tag.getCode(), 1, 1, "corridor", MEASURED_AT_MS), t0, true);

    Device after = deviceService.findById(tag.getId()).orElseThrow();
    assertThat(after.getLastSeenAt()).isEqualTo(t0);
    assertThat(recorder.positionsFor(tag.getCode()).getFirst().replay())
        .as("재생 API 로 넣은 위치는 replay=true")
        .isTrue();
  }

  @Test
  void sameTagIsSentAtMostTwicePerSecondUnlessStateOrZoneChanges() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    Instant t0 = Instant.now();

    assertThat(service.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS), t0, false))
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(
            service.accept(
                valid(code, 1.1, 1, "corridor", MEASURED_AT_MS + 200), t0.plusMillis(200), false))
        .as("500ms 안에는 메모리만 갱신")
        .isEqualTo(IngestOutcome.STORED);
    assertThat(livePositions.lastOf(code)).map(PositionUpdated::x).contains(1.1);
    assertThat(
            service.accept(
                valid(code, 1.2, 1, "corridor", MEASURED_AT_MS + 400), t0.plusMillis(400), false))
        .isEqualTo(IngestOutcome.STORED);
    assertThat(
            service.accept(
                valid(code, 1.3, 1, "corridor", MEASURED_AT_MS + 500), t0.plusMillis(500), false))
        .as("500ms 가 지나면 보낸다")
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(
            service.accept(
                valid(code, 1.4, 1, "room-301", MEASURED_AT_MS + 600), t0.plusMillis(600), false))
        .as("구역이 바뀌면 간격과 상관없이 보낸다")
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(
            service.accept(
                report(code, 1.5, 1.0, "room-301", PositionState.DEGRADED, MEASURED_AT_MS + 700),
                t0.plusMillis(700),
                false))
        .as("상태가 바뀌면 간격과 상관없이 보낸다")
        .isEqualTo(IngestOutcome.PUBLISHED);

    assertThat(recorder.positionsFor(code))
        .extracting(PositionUpdated::x)
        .containsExactly(1.0, 1.3, 1.4, 1.5);
  }

  @Test
  void olderOrDuplicateMeasurementsAreDropped() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    Instant t0 = Instant.now();
    service.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS), t0, false);

    assertThat(
            service.accept(
                valid(code, 9, 9, "corridor", MEASURED_AT_MS - 100), t0.plusSeconds(1), false))
        .isEqualTo(IngestOutcome.DROPPED_OUT_OF_ORDER);
    assertThat(
            service.accept(valid(code, 9, 9, "corridor", MEASURED_AT_MS), t0.plusSeconds(1), false))
        .as("같은 측정 시각은 중복")
        .isEqualTo(IngestOutcome.DROPPED_OUT_OF_ORDER);

    assertThat(livePositions.lastOf(code)).map(PositionUpdated::x).contains(1.0);
    assertThat(recorder.positionsFor(code)).hasSize(1);
  }

  @Test
  void nursePhonesUnknownTagsAndMalformedReportsAreDropped() {
    Device tag = newTag("ward-3");
    Instant now = Instant.now();

    PositionReport nursePhone =
        new PositionReport(
            "nurse1",
            TargetKind.NURSE_PHONE,
            1.0,
            1.0,
            "corridor",
            PositionState.VALID,
            MEASURED_AT_MS);
    assertThat(service.accept(nursePhone, now, false))
        .isEqualTo(IngestOutcome.DROPPED_NOT_PATIENT_TAG);

    assertThat(service.accept(valid("no-such-tag", 1, 1, "corridor", MEASURED_AT_MS), now, false))
        .isEqualTo(IngestOutcome.DROPPED_UNKNOWN_DEVICE);

    assertThat(
            service.accept(
                report(tag.getCode(), 1.0, null, "corridor", PositionState.VALID, MEASURED_AT_MS),
                now,
                false))
        .as("valid 인데 y 가 없다")
        .isEqualTo(IngestOutcome.DROPPED_MALFORMED);
    assertThat(
            service.accept(
                report(
                    tag.getCode(), null, null, "corridor", PositionState.UNKNOWN, MEASURED_AT_MS),
                now,
                false))
        .as("unknown 인데 구역이 있다")
        .isEqualTo(IngestOutcome.DROPPED_MALFORMED);
    assertThat(service.accept(null, now, false)).isEqualTo(IngestOutcome.DROPPED_MALFORMED);

    assertThat(recorder.sent).isEmpty();
    assertThat(livePositions.snapshot()).isEmpty();
  }

  @Test
  void tagWithoutWardIsDroppedBecauseThereIsNoChannel() {
    Device tag = newTag(null);

    assertThat(
            service.accept(
                valid(tag.getCode(), 1, 1, "corridor", MEASURED_AT_MS), Instant.now(), false))
        .isEqualTo(IngestOutcome.DROPPED_NO_WARD);
    assertThat(recorder.sent).isEmpty();
  }

  @Test
  void aBatchIsProcessedInOrderAndEachOutcomeIsReported() {
    Device a = newTag("ward-3");
    Device b = newTag("ward-3");
    Instant now = Instant.now();

    List<IngestOutcome> outcomes =
        service.acceptAll(
            List.of(
                valid(a.getCode(), 1, 1, "corridor", MEASURED_AT_MS),
                valid("no-such-tag", 1, 1, "corridor", MEASURED_AT_MS),
                valid(b.getCode(), 2, 2, "corridor", MEASURED_AT_MS)),
            now,
            false);

    assertThat(outcomes)
        .containsExactly(
            IngestOutcome.PUBLISHED, IngestOutcome.DROPPED_UNKNOWN_DEVICE, IngestOutcome.PUBLISHED);
    assertThat(recorder.sent)
        .extracting(s -> ((PositionUpdated) s.payload()).targetId())
        .containsExactly(a.getCode(), b.getCode());
  }

  @Test
  void afterTheMonitorMarksStaleTheNextPositionIsSentImmediately() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    PositionStateMonitor monitor =
        new PositionStateMonitor(livePositions, recorder, PositionTestSupport.props(null));
    Instant t0 = Instant.now();

    service.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    assertThat(monitor.check(t0.plusSeconds(4))).isEqualTo(1);
    assertThat(livePositions.lastOf(code))
        .map(PositionUpdated::state)
        .contains(PositionState.STALE);

    // 마지막 전송(stale, t0+4s) 뒤 100ms 밖에 안 지났지만 상태가 stale → valid 로 바뀌므로 바로 보낸다
    assertThat(
            service.accept(
                valid(code, 2, 2, "corridor", MEASURED_AT_MS + 100), t0.plusMillis(4_100), false))
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(recorder.positionsFor(code))
        .extracting(PositionUpdated::state)
        .containsExactly(PositionState.VALID, PositionState.STALE, PositionState.VALID);

    // unknown 뒤에도 새 위치가 오면 좌표·구역이 돌아온다
    assertThat(monitor.check(t0.plusSeconds(40))).isEqualTo(1);
    assertThat(livePositions.lastOf(code)).map(PositionUpdated::x).isEmpty();
    service.accept(valid(code, 3, 3, "room-301", MEASURED_AT_MS + 200), t0.plusSeconds(41), false);
    PositionUpdated restored = recorder.positionsFor(code).getLast();
    assertThat(restored.state()).isEqualTo(PositionState.VALID);
    assertThat(restored.x()).isEqualTo(3.0);
    assertThat(restored.zoneId()).isEqualTo("room-301");
    assertThat(monitor.check(t0.plusSeconds(42))).as("새 위치 뒤 1초는 그대로").isZero();
  }

  @Test
  void unlinkingThePatientDropsTheIdImmediatelyEvenIfTheTagIsSilent() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    String patient = "P-" + UUID.randomUUID().toString().substring(0, 8);
    Instant t0 = Instant.now();
    patientLinkService.link(code, patient);

    service.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    assertThat(recorder.positionsFor(code).getLast().emrPatientId()).isEqualTo(patient);

    patientLinkService.unlink(code);
    service.syncPatientLinks(Instant.now());
    assertThat(recorder.positionsFor(code)).as("태그가 조용해도 동기화 때 환자 없는 위치를 한 번 보낸다").hasSize(2);
    assertThat(recorder.positionsFor(code).getLast().emrPatientId()).isNull();
    assertThat(recorder.positionsFor(code).getLast().x()).isEqualTo(1.0);
    assertThat(livePositions.lastOfPatient(patient)).isEmpty();

    service.syncPatientLinks(Instant.now());
    assertThat(recorder.positionsFor(code)).as("같은 상태면 다시 보내지 않는다").hasSize(2);
    assertThat(service.relink("never-seen-tag", patient, t0)).as("위치가 없던 태그는 만들지 않는다").isFalse();
    assertThat(livePositions.lastOf("never-seen-tag")).isEmpty();

    service.accept(valid(code, 1, 1, "corridor", MEASURED_AT_MS + 1), t0.plusSeconds(1), false);
    assertThat(recorder.positionsFor(code).getLast().emrPatientId()).isNull();
  }

  @Test
  void aPatientMovedToAnotherTagIsFoundOnTheNewestTag() {
    Device oldTag = newTag("ward-3");
    Device newTag = newTag("ward-3");
    String patient = "P-" + UUID.randomUUID().toString().substring(0, 8);
    Instant t0 = Instant.now();

    patientLinkService.link(oldTag.getCode(), patient);
    service.accept(valid(oldTag.getCode(), 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    patientLinkService.unlink(oldTag.getCode());
    service.syncPatientLinks(Instant.now());
    patientLinkService.link(newTag.getCode(), patient);
    service.syncPatientLinks(Instant.now());
    service.accept(
        valid(newTag.getCode(), 5, 5, "room-301", MEASURED_AT_MS), t0.plusSeconds(1), false);

    assertThat(livePositions.lastOfPatient(patient)).map(PositionUpdated::x).contains(5.0);
    assertThat(livePositions.lastOf(oldTag.getCode()))
        .as("옛 태그에서는 환자가 빠진다")
        .map(PositionUpdated::emrPatientId)
        .isEmpty();
    assertThat(livePositions.byWard("ward-3"))
        .filteredOn(p -> patient.equals(p.emrPatientId()))
        .as("병동 목록에 그 환자는 한 번만")
        .hasSize(1);
  }

  @Test
  void switchingBetweenReplayAndLiveDoesNotTreatTheOtherClockAsOutOfOrder() {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    Instant t0 = Instant.now();

    // 재생 데이터는 시뮬레이터 상대 시각처럼 실제 시계와 상관없는 값이 올 수 있다
    long liveNow = Instant.now().toEpochMilli();
    assertThat(service.accept(valid(code, 1, 1, "corridor", liveNow), t0, false))
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(service.accept(valid(code, 2, 2, "corridor", 1_000L), t0.plusSeconds(1), true))
        .as("재생으로 바뀌면 시각을 비교하지 않는다")
        .isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(service.accept(valid(code, 3, 3, "corridor", 900L), t0.plusSeconds(2), true))
        .as("같은 재생 안에서는 순서를 본다")
        .isEqualTo(IngestOutcome.DROPPED_OUT_OF_ORDER);
    assertThat(service.accept(valid(code, 4, 4, "corridor", liveNow + 1), t0.plusSeconds(3), false))
        .as("재생 뒤 실제 위치가 다시 오면 받는다")
        .isEqualTo(IngestOutcome.PUBLISHED);

    assertThat(recorder.positionsFor(code))
        .extracting(PositionUpdated::replay)
        .containsExactly(false, true, false);
  }

  @Test
  void aDeviceOfAnotherKindWithTheSameCodeIsNotAcceptedAsAPatientTag() {
    Device anchor =
        deviceService.register(
            new DeviceRegisterRequest(
                "pos-anchor-" + UUID.randomUUID().toString().substring(0, 8),
                "anchor",
                "c33_shield",
                null,
                "ward-3",
                null));

    assertThat(
            service.accept(
                valid(anchor.getCode(), 1, 1, "corridor", MEASURED_AT_MS), Instant.now(), false))
        .isEqualTo(IngestOutcome.DROPPED_UNKNOWN_DEVICE);
    assertThat(recorder.sent).isEmpty();
  }

  @Test
  void aFailingRealtimeChannelDoesNotLoseThePositionOrTheDeviceTouch() {
    Device tag = newTag("ward-3");
    RealtimePublisher broken =
        new RealtimePublisher() {
          @Override
          public void broadcast(String wardId, String type, Object payload) {
            throw new IllegalStateException("channel down");
          }

          @Override
          public long currentSeq(String wardId) {
            return 0;
          }
        };
    PositionIngestService withBrokenChannel =
        new PositionIngestService(
            deviceService,
            wardService,
            patientLinkService,
            livePositions,
            broken,
            PositionTestSupport.props(null));
    Instant t0 = Instant.now().truncatedTo(ChronoUnit.MICROS);

    IngestOutcome outcome =
        withBrokenChannel.accept(valid(tag.getCode(), 1, 1, "corridor", MEASURED_AT_MS), t0, false);

    assertThat(outcome).isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(livePositions.lastOf(tag.getCode())).map(PositionUpdated::x).contains(1.0);
    assertThat(deviceService.findById(tag.getId()).orElseThrow().getLastSeenAt()).isEqualTo(t0);
  }

  @Test
  void concurrentReportsForOneTagKeepTheNewestWithoutErrors() throws Exception {
    Device tag = newTag("ward-3");
    String code = tag.getCode();
    int threads = 8;
    int perThread = 40;
    Instant t0 = Instant.now();
    ConcurrentLinkedQueue<IngestOutcome> outcomes = new ConcurrentLinkedQueue<>();
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        int offset = t;
        futures.add(
            pool.submit(
                () -> {
                  for (int k = 0; k < perThread; k++) {
                    long measured = MEASURED_AT_MS + (long) k * threads + offset;
                    outcomes.add(
                        service.accept(
                            valid(code, k, offset, "corridor", measured),
                            t0.plusMillis(measured - MEASURED_AT_MS),
                            false));
                  }
                }));
      }
      for (Future<?> f : futures) {
        f.get(30, TimeUnit.SECONDS); // 예외가 있었으면 여기서 터진다
      }
    } finally {
      pool.shutdownNow();
    }

    assertThat(outcomes).hasSize(threads * perThread).doesNotContain(IngestOutcome.FAILED);
    long newest = MEASURED_AT_MS + (long) (perThread - 1) * threads + (threads - 1);
    assertThat(livePositions.lastOf(code))
        .as("스레드가 섞여 들어와도 마지막은 가장 최근 측정")
        .map(PositionUpdated::measuredAt)
        .contains(Instant.ofEpochMilli(newest));
    assertThat(livePositions.byWard("ward-3").stream().filter(p -> p.targetId().equals(code)))
        .hasSize(1);
    assertThat(recorder.positionsFor(code))
        .as("보낸 순서대로 측정 시각이 늘어난다")
        .extracting(PositionUpdated::measuredAt)
        .isSorted();
  }

  private Device newTag(String wardCode) {
    return deviceService.register(
        new DeviceRegisterRequest(
            "pos-" + UUID.randomUUID().toString().substring(0, 8),
            Device.PATIENT_TAG,
            "stella",
            null,
            wardCode,
            null));
  }
}
