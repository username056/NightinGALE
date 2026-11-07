package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.PatientMatchMethod;
import com.ssafy.nightingale.charting.PatientMatchStatus;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.domain.CaptureCandidateTag;
import com.ssafy.nightingale.charting.repository.CaptureCandidateTagRepository;
import com.ssafy.nightingale.device.domain.Device;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** #322: 첫 환자 태그 하나만 보고, Capture 시점 연결로 판정 */
@ExtendWith(MockitoExtension.class)
class PatientMatcherTest {

  private static final Instant CAPTURED_AT = Instant.parse("2026-11-05T01:00:00Z");

  @Mock private CaptureCandidateTagRepository candidateTagRepository;
  @Mock private DeviceService deviceService;
  @Mock private PatientLinkService patientLinkService;
  @InjectMocks private PatientMatcher matcher;

  private final Capture capture = capture();

  @Test
  void noCandidateNeedsReview() {
    given(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId()))
        .willReturn(List.of());

    PatientMatch match = matcher.match(capture);

    assertThat(match.status()).isEqualTo(PatientMatchStatus.REVIEW_REQUIRED);
    assertThat(match.reason()).isEqualTo(PatientMatcher.REASON_NO_CANDIDATE);
  }

  @Test
  void nearestPatientTagLinkedAtCaptureTimeMatches() {
    UUID tagDeviceId = UUID.randomUUID();
    candidates("nurse-phone", "tag-1", "tag-2");
    Device phone = device(false, UUID.randomUUID());
    Device tag = device(true, tagDeviceId);
    given(deviceService.findByCode("nurse-phone")).willReturn(Optional.of(phone));
    given(deviceService.findByCode("tag-1")).willReturn(Optional.of(tag));
    given(patientLinkService.patientAt(tagDeviceId, CAPTURED_AT)).willReturn(Optional.of("P-001"));

    PatientMatch match = matcher.match(capture);

    assertThat(match.status()).isEqualTo(PatientMatchStatus.MATCHED);
    assertThat(match.emrPatientId()).isEqualTo("P-001");
    assertThat(match.method()).isEqualTo(PatientMatchMethod.TAG_PROXIMITY);
    verify(deviceService, never()).findByCode("tag-2");
  }

  @Test
  void unlinkedFirstPatientTagDoesNotFallBackToTheNextCandidate() {
    UUID tagDeviceId = UUID.randomUUID();
    candidates("tag-1", "tag-2");
    given(deviceService.findByCode("tag-1")).willReturn(Optional.of(device(true, tagDeviceId)));
    given(patientLinkService.patientAt(tagDeviceId, CAPTURED_AT)).willReturn(Optional.empty());

    PatientMatch match = matcher.match(capture);

    assertThat(match.status()).isEqualTo(PatientMatchStatus.REVIEW_REQUIRED);
    assertThat(match.reason()).isEqualTo(PatientMatcher.REASON_NOT_LINKED);
    verify(deviceService, never()).findByCode("tag-2");
  }

  @Test
  void unregisteredFirstTagNeedsReview() {
    candidates("unknown", "tag-2");
    given(deviceService.findByCode("unknown")).willReturn(Optional.empty());

    PatientMatch match = matcher.match(capture);

    assertThat(match.status()).isEqualTo(PatientMatchStatus.REVIEW_REQUIRED);
    assertThat(match.reason()).isEqualTo(PatientMatcher.REASON_UNREGISTERED);
    verify(patientLinkService, never()).patientAt(any(), any());
  }

  private void candidates(String... tagIds) {
    List<CaptureCandidateTag> list =
        java.util.stream.IntStream.range(0, tagIds.length)
            .mapToObj(i -> CaptureCandidateTag.candidate(capture.getId(), i + 1, tagIds[i]))
            .toList();
    given(candidateTagRepository.findByCaptureIdOrderByCandidateOrder(capture.getId()))
        .willReturn(list);
  }

  private static Device device(boolean patientTag, UUID id) {
    Device device =
        Device.register(
            "code-" + id, patientTag ? Device.PATIENT_TAG : "nurse_phone", null, null, null, null);
    ReflectionTestUtils.setField(device, "id", id);
    return device;
  }

  private static Capture capture() {
    Capture capture =
        Capture.record(
            "N-001",
            UUID.randomUUID(),
            UUID.randomUUID(),
            TemplateType.ROUNDING,
            CAPTURED_AT,
            null,
            null);
    ReflectionTestUtils.setField(capture, "id", UUID.randomUUID());
    return capture;
  }
}
