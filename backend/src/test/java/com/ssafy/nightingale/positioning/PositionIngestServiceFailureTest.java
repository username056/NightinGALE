package com.ssafy.nightingale.positioning;

import static com.ssafy.nightingale.positioning.PositionTestSupport.MEASURED_AT_MS;
import static com.ssafy.nightingale.positioning.PositionTestSupport.valid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DB 같은 바깥 것이 실패할 때의 수신 처리. 장치 조회가 죽으면 그 한 건만 실패하고 배열의 나머지는 계속 처리하며, 장치 수신 기록이 실패해도 위치는 보낸다. 조회 캐시와
 * 장치 수신 기록 간격도 여기서 본다. 장치·병동·연결은 가짜(Mockito). Docker 불필요.
 */
class PositionIngestServiceFailureTest {

  private final DeviceService deviceService = mock(DeviceService.class);
  private final WardService wardService = mock(WardService.class);
  private final PatientLinkService patientLinkService = mock(PatientLinkService.class);
  private final Recorder recorder = new Recorder();
  private final LivePositions livePositions = new LivePositions();
  private final PositionIngestService service =
      new PositionIngestService(
          deviceService,
          wardService,
          patientLinkService,
          livePositions,
          recorder,
          PositionTestSupport.props(null));

  private final UUID wardId = UUID.randomUUID();
  private final Device okTag =
      Device.register("ok-tag", Device.PATIENT_TAG, null, null, wardId, null);
  private final Device badTag =
      Device.register("bad-tag", Device.PATIENT_TAG, null, null, wardId, null);

  @BeforeEach
  void setUp() {
    // 저장하지 않은 가짜 장치라 ID 를 직접 넣는다(캐시·touch 가 장치 ID 를 키로 쓴다)
    ReflectionTestUtils.setField(okTag, "id", UUID.randomUUID());
    ReflectionTestUtils.setField(badTag, "id", UUID.randomUUID());
    given(deviceService.findByCode("ok-tag")).willReturn(Optional.of(okTag));
    given(deviceService.findByCode("bad-tag"))
        .willThrow(new DataAccessResourceFailureException("db down"));
    given(wardService.codeOf(wardId)).willReturn(Optional.of("ward-3"));
    given(patientLinkService.currentPatients(anyCollection())).willReturn(Map.of());
  }

  @Test
  void aSingleReportPropagatesTheFailureToTheCaller() {
    assertThatThrownBy(
            () -> service.accept(valid("bad-tag", 1, 1, "corridor", MEASURED_AT_MS), now(), false))
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(recorder.sent).isEmpty();
    assertThat(livePositions.snapshot()).isEmpty();
  }

  @Test
  void inABatchOnlyTheFailingReportIsMarkedAndTheRestGoThrough() {
    List<IngestOutcome> outcomes =
        service.acceptAll(
            List.of(
                valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS),
                valid("bad-tag", 1, 1, "corridor", MEASURED_AT_MS),
                valid("ok-tag", 2, 2, "room-301", MEASURED_AT_MS + 1)),
            now(),
            false);

    assertThat(outcomes)
        .containsExactly(IngestOutcome.PUBLISHED, IngestOutcome.FAILED, IngestOutcome.PUBLISHED);
    assertThat(recorder.positionsFor("ok-tag")).hasSize(2);
    assertThat(livePositions.lastOf("ok-tag")).map(PositionUpdated::zoneId).contains("room-301");
  }

  @Test
  void aFailingDeviceTouchStillPublishesThePosition() {
    willThrow(new DataAccessResourceFailureException("db down"))
        .given(deviceService)
        .touch(any(), any(), any());

    IngestOutcome outcome =
        service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), now(), false);

    assertThat(outcome).isEqualTo(IngestOutcome.PUBLISHED);
    assertThat(recorder.positionsFor("ok-tag")).hasSize(1);
    then(deviceService).should().touch(eq(okTag.getId()), any(), eq(null));
  }

  @Test
  void aFailingPatientLookupFailsThatReportOnly() {
    given(patientLinkService.currentPatients(anyCollection()))
        .willThrow(new DataAccessResourceFailureException("db down"))
        .willReturn(Map.of(okTag.getId(), "P-0003"));

    List<IngestOutcome> outcomes =
        service.acceptAll(
            List.of(
                valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS),
                valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1)),
            now(),
            false);

    assertThat(outcomes).containsExactly(IngestOutcome.FAILED, IngestOutcome.PUBLISHED);
    assertThat(recorder.positionsFor("ok-tag"))
        .singleElement()
        .satisfies(p -> assertThat(p.emrPatientId()).isEqualTo("P-0003"));
  }

  @Test
  void aNullEntryInABatchIsMalformedNotAFailure() {
    List<PositionReport> reports = new java.util.ArrayList<>();
    reports.add(null);
    reports.add(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS));

    assertThat(service.acceptAll(reports, now(), false))
        .containsExactly(IngestOutcome.DROPPED_MALFORMED, IngestOutcome.PUBLISHED);
  }

  @Test
  void deviceAndPatientAreLookedUpOncePerCacheLifetime() {
    Instant t0 = now();
    service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    service.accept(valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1), t0.plusSeconds(1), false);
    service.accept(
        valid("ok-tag", 3, 3, "corridor", MEASURED_AT_MS + 2), t0.plusSeconds(59), false);

    then(deviceService).should(times(1)).findByCode("ok-tag");
    then(patientLinkService).should(times(1)).currentPatients(anyCollection());
    then(wardService).should(times(1)).codeOf(wardId);

    service.accept(
        valid("ok-tag", 4, 4, "corridor", MEASURED_AT_MS + 3), t0.plusSeconds(61), false);
    then(deviceService).should(times(2)).findByCode("ok-tag");
  }

  @Test
  void theSyncReadsAllTrackedTagsInOneQueryAndFixesOnlyChangedOnes() {
    Device other =
        withId(Device.register("other-tag", Device.PATIENT_TAG, null, null, wardId, null));
    given(deviceService.findByCode("other-tag")).willReturn(Optional.of(other));
    Instant t0 = now();
    service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    service.accept(valid("other-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    assertThat(recorder.sent).hasSize(2);

    given(patientLinkService.currentPatients(anyCollection()))
        .willReturn(Map.of(okTag.getId(), "P-0003"));
    assertThat(service.syncPatientLinks(t0.plusSeconds(1))).as("ok-tag 만 바뀜").isEqualTo(1);
    then(patientLinkService)
        .should(times(3))
        .currentPatients(anyCollection()); // 수신 2번 + 동기화 1번(태그 전부를 한 번에)
    assertThat(recorder.positionsFor("ok-tag").getLast().emrPatientId()).isEqualTo("P-0003");
    assertThat(recorder.positionsFor("other-tag")).hasSize(1);
    assertThat(livePositions.lastOfPatient("P-0003"))
        .map(PositionUpdated::targetId)
        .contains("ok-tag");

    assertThat(service.syncPatientLinks(t0.plusSeconds(2))).as("그대로면 보내지 않음").isZero();
    assertThat(recorder.sent).hasSize(3);

    // 다음 위치는 캐시에서 환자를 가져가고 DB 는 다시 묻지 않는다
    service.accept(valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1), t0.plusSeconds(3), false);
    assertThat(recorder.positionsFor("ok-tag").getLast().emrPatientId()).isEqualTo("P-0003");
    then(deviceService).should(times(1)).findByCode("ok-tag");

    given(patientLinkService.currentPatients(anyCollection())).willReturn(Map.of());
    assertThat(service.syncPatientLinks(t0.plusSeconds(4))).as("해제도 잡는다").isEqualTo(1);
    assertThat(recorder.positionsFor("ok-tag").getLast().emrPatientId()).isNull();
  }

  @Test
  void theSyncDoesNothingWhenNothingIsTrackedAndSurvivesADatabaseError() {
    assertThat(service.syncPatientLinks(now())).isZero();
    then(patientLinkService).should(times(0)).currentPatients(anyCollection());

    service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), now(), false);
    given(patientLinkService.currentPatients(anyCollection()))
        .willThrow(new DataAccessResourceFailureException("db down"));
    assertThatThrownBy(() -> service.syncPatientLinks(now().plusSeconds(1)))
        .as("스케줄러(PatientLinkSync)가 잡아서 로그만 남긴다")
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(livePositions.lastOf("ok-tag")).as("메모리는 그대로").isPresent();
  }

  @Test
  void unknownTagsAreNotCachedSoARegisteredTagIsPickedUp() {
    given(deviceService.findByCode("new-tag"))
        .willReturn(Optional.empty())
        .willReturn(
            Optional.of(
                withId(Device.register("new-tag", Device.PATIENT_TAG, null, null, wardId, null))));

    assertThat(service.accept(valid("new-tag", 1, 1, "corridor", MEASURED_AT_MS), now(), false))
        .isEqualTo(IngestOutcome.DROPPED_UNKNOWN_DEVICE);
    assertThat(service.accept(valid("new-tag", 1, 1, "corridor", MEASURED_AT_MS), now(), false))
        .as("등록되자마자 받는다")
        .isEqualTo(IngestOutcome.PUBLISHED);
  }

  @Test
  void deviceLastSeenIsWrittenAtMostOnceEveryFiveSeconds() {
    Instant t0 = now();
    service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    service.accept(valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1), t0.plusSeconds(1), false);
    service.accept(
        valid("ok-tag", 3, 3, "corridor", MEASURED_AT_MS + 2), t0.plusMillis(4_999), false);
    then(deviceService).should(times(1)).touch(eq(okTag.getId()), any(), eq(null));

    service.accept(valid("ok-tag", 4, 4, "corridor", MEASURED_AT_MS + 3), t0.plusSeconds(5), false);
    then(deviceService).should(times(2)).touch(eq(okTag.getId()), any(), eq(null));
    then(deviceService).should().touch(okTag.getId(), t0.plusSeconds(5), null);
  }

  @Test
  void aFailedTouchIsRetriedOnTheNextPosition() {
    willThrow(new DataAccessResourceFailureException("db down"))
        .willDoNothing()
        .given(deviceService)
        .touch(any(), any(), any());
    Instant t0 = now();

    service.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    service.accept(
        valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1), t0.plusMillis(100), false);

    then(deviceService).should(times(2)).touch(eq(okTag.getId()), any(), eq(null));
  }

  @Test
  void aShortCacheTtlExpiresAndRefreshesFromTheDatabase() {
    NightingaleProperties shortTtl =
        new NightingaleProperties(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            new NightingaleProperties.Positioning(
                null,
                Duration.ofSeconds(3),
                Duration.ofSeconds(30),
                Duration.ofMillis(500),
                Duration.ofMillis(200)));
    PositionIngestService shortLived =
        new PositionIngestService(
            deviceService, wardService, patientLinkService, livePositions, recorder, shortTtl);
    Instant t0 = now();

    shortLived.accept(valid("ok-tag", 1, 1, "corridor", MEASURED_AT_MS), t0, false);
    shortLived.accept(
        valid("ok-tag", 2, 2, "corridor", MEASURED_AT_MS + 1), t0.plusMillis(100), false);
    then(deviceService).should(times(1)).findByCode("ok-tag");

    shortLived.accept(
        valid("ok-tag", 3, 3, "corridor", MEASURED_AT_MS + 2), t0.plusMillis(300), false);
    then(deviceService).should(times(2)).findByCode("ok-tag");
  }

  private static Device withId(Device device) {
    ReflectionTestUtils.setField(device, "id", UUID.randomUUID());
    return device;
  }

  private static Instant now() {
    return Instant.parse("2026-11-04T01:00:00Z");
  }
}
