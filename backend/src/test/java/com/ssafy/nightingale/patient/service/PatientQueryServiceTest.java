package com.ssafy.nightingale.patient.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.ssafy.nightingale.emr.client.EmrPatient;
import com.ssafy.nightingale.emr.client.EmrPatientStatus;
import com.ssafy.nightingale.emr.dto.EmrPatientLookup;
import com.ssafy.nightingale.emr.service.EmrPatientService;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse;
import com.ssafy.nightingale.patient.dto.PatientDetailResponse.PositionView;
import com.ssafy.nightingale.positioning.LivePositions;
import com.ssafy.nightingale.positioning.LivePositions.Tracked;
import com.ssafy.nightingale.positioning.MonitoringStates;
import com.ssafy.nightingale.positioning.PositionState;
import com.ssafy.nightingale.positioning.PositionUpdated;
import com.ssafy.nightingale.positioning.TargetKind;
import com.ssafy.nightingale.ward.service.LayoutService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 환자 한 명(API-07)의 위치 고르기. 통합 테스트({@code PatientApiTest})에서는 1초 연결 동기화가 메모리 위치의 환자를 DB 연결로 되돌려 "태그를
 * 옮긴 직후" 를 안정적으로 만들 수 없어 여기서 본다. Docker 불필요.
 */
class PatientQueryServiceTest {

  private static final String PATIENT = "P-1";
  private static final String TAG = "tag-1";

  private final EmrPatientService emr = mock(EmrPatientService.class);
  private final PatientLinkService links = mock(PatientLinkService.class);
  private final LivePositions livePositions = new LivePositions();
  private final LayoutService layouts = mock(LayoutService.class);
  private final PatientQueryService service =
      new PatientQueryService(emr, links, livePositions, new MonitoringStates(), layouts);

  @BeforeEach
  void setUp() {
    given(emr.lookup(PATIENT))
        .willReturn(Optional.of(new EmrPatientLookup(patient(), false, Instant.now())));
    given(links.tagOf(PATIENT)).willReturn(Optional.of(TAG));
  }

  /** 태그를 막 옮겨 메모리 위치가 아직 앞 환자 것이면(연결 동기화 1초 전) 새 환자의 위치로 보이지 않는다 */
  @Test
  void aPositionStillRecordedForThePreviousPatientIsNotShown() {
    track("P-previous", "room-303");

    PatientDetailResponse response = service.get(PATIENT);

    assertThat(response.tagId()).isEqualTo(TAG);
    assertThat(response.position()).isNull();
  }

  @Test
  void noLinkedTagMeansNoPositionEvenIfTheTagIsTracked() {
    given(links.tagOf(PATIENT)).willReturn(Optional.empty());
    track(PATIENT, "room-303");

    PatientDetailResponse response = service.get(PATIENT);

    assertThat(response.tagId()).isNull();
    assertThat(response.position()).isNull();
  }

  /** 병동에 도면이 없으면 구역 이름만 비우고 위치는 준다 */
  @Test
  void aWardWithoutLayoutStillGivesThePositionWithoutZoneName() {
    given(layouts.active("ward-3"))
        .willThrow(new BusinessException(ErrorCode.WARD_LAYOUT_NOT_FOUND));
    track(PATIENT, "room-303");

    PositionView position = service.get(PATIENT).position();

    assertThat(position).isNotNull();
    assertThat(position.x()).isEqualTo(2.0);
    assertThat(position.zoneId()).isEqualTo("room-303");
    assertThat(position.zoneName()).isNull();
    assertThat(position.state()).isEqualTo("valid");
  }

  private void track(String emrPatientId, String zoneId) {
    PositionUpdated last =
        new PositionUpdated(
            TAG,
            TargetKind.PATIENT_TAG,
            emrPatientId,
            2.0,
            3.0,
            zoneId,
            PositionState.VALID,
            Instant.parse("2026-11-11T05:00:00Z"),
            false);
    livePositions.compute(TAG, before -> new Tracked(last, Instant.now(), Instant.now(), "ward-3"));
  }

  private static EmrPatient patient() {
    return new EmrPatient(
        PATIENT,
        "ward-3",
        "이순자",
        LocalDate.of(1941, 3, 2),
        "F",
        "307호",
        1,
        false,
        "진단",
        LocalDate.of(2026, 10, 1),
        EmrPatientStatus.ADMITTED,
        Instant.now());
  }
}
