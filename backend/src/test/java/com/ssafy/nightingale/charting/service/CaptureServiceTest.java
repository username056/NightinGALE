package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.domain.Capture;
import com.ssafy.nightingale.charting.dto.AudioReferenceDto;
import com.ssafy.nightingale.charting.dto.CaptureCreateRequest;
import com.ssafy.nightingale.charting.dto.UtteranceDto;
import com.ssafy.nightingale.charting.repository.CaptureRepository;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 유일성 충돌 뒤 판정. 실제 DB 동시 요청 테스트(CaptureApiTest)는 타이밍에 따라 충돌 경로를 안 탈 수도 있어서, 저장이 충돌로 실패한 상황을 직접 만들어
 * 확인한다.
 */
@ExtendWith(MockitoExtension.class)
class CaptureServiceTest {

  private static final String STAFF_ID = "N-001";
  private static final UUID CLIENT_CAPTURE_ID = UUID.randomUUID();
  private static final UUID AUDIO_ID = UUID.randomUUID();
  private static final UUID EXISTING_ID = UUID.randomUUID();

  @Mock private CaptureRepository captureRepository;
  @Mock private CaptureWriteService writeService;
  @InjectMocks private CaptureService captureService;

  @Test
  void retransmissionReturnsTheExistingCaptureWithoutWriting() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.of(existingCapture()));

    assertThat(captureService.accept(STAFF_ID, "ward-3", request())).isEqualTo(EXISTING_ID);
    verify(writeService, never()).create(anyString(), any(), any());
  }

  @Test
  void newCaptureIsWritten() {
    UUID created = UUID.randomUUID();
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty());
    given(writeService.create(anyString(), any(), any())).willReturn(created);

    assertThat(captureService.accept(STAFF_ID, "ward-3", request())).isEqualTo(created);
  }

  @Test
  void keyConflictReturnsTheCaptureThatWon() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty(), Optional.of(existingCapture()));
    given(writeService.create(anyString(), any(), any()))
        .willThrow(new DataIntegrityViolationException("uk_capture_staff_client"));

    assertThat(captureService.accept(STAFF_ID, "ward-3", request())).isEqualTo(EXISTING_ID);
  }

  /** 같은 요청 둘이 겹쳐도 PostgreSQL 이 음성 유일성을 먼저 보고할 수 있다. 제약 이름이 아니라 재조회로 판정한다. */
  @Test
  void audioConstraintReportedForASameKeyRaceStillReturnsTheWinner() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty(), Optional.of(existingCapture()));
    given(writeService.create(anyString(), any(), any()))
        .willThrow(new DataIntegrityViolationException("uk_capture_audio_asset"));

    assertThat(captureService.accept(STAFF_ID, "ward-3", request())).isEqualTo(EXISTING_ID);
    verify(captureRepository, never()).existsByAudioAssetId(any());
  }

  @Test
  void audioTakenByAnotherKeyIsAlreadyUsed() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty());
    given(writeService.create(anyString(), any(), any()))
        .willThrow(new DataIntegrityViolationException("uk_capture_audio_asset"));
    given(captureRepository.existsByAudioAssetId(AUDIO_ID)).willReturn(true);

    assertThatThrownBy(() -> captureService.accept(STAFF_ID, "ward-3", request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CHARTING_AUDIO_ALREADY_USED));
  }

  @Test
  void alreadyUsedAudioFromASameKeyRaceReturnsTheWinner() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty(), Optional.of(existingCapture()));
    given(writeService.create(anyString(), any(), any()))
        .willThrow(new BusinessException(ErrorCode.CHARTING_AUDIO_ALREADY_USED));

    assertThat(captureService.accept(STAFF_ID, "ward-3", request())).isEqualTo(EXISTING_ID);
  }

  @Test
  void alreadyUsedAudioWithoutTheSameKeyKeepsTheConflict() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty());
    BusinessException conflict = new BusinessException(ErrorCode.CHARTING_AUDIO_ALREADY_USED);
    given(writeService.create(anyString(), any(), any())).willThrow(conflict);

    assertThatThrownBy(() -> captureService.accept(STAFF_ID, "ward-3", request()))
        .isSameAs(conflict);
  }

  @Test
  void otherIntegrityErrorsAreNotHidden() {
    DataIntegrityViolationException conflict = new DataIntegrityViolationException("other");
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty());
    given(writeService.create(anyString(), any(), any())).willThrow(conflict);
    given(captureRepository.existsByAudioAssetId(AUDIO_ID)).willReturn(false);

    assertThatThrownBy(() -> captureService.accept(STAFF_ID, "ward-3", request()))
        .isSameAs(conflict);
  }

  @Test
  void validationErrorsFromTheWriterPassThroughWithoutRecovery() {
    given(captureRepository.findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID))
        .willReturn(Optional.empty());
    given(writeService.create(anyString(), any(), any()))
        .willThrow(new BusinessException(ErrorCode.CHARTING_AUDIO_NOT_READY));

    assertThatThrownBy(() -> captureService.accept(STAFF_ID, "ward-3", request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CHARTING_AUDIO_NOT_READY));
    verify(captureRepository, times(1))
        .findByStaffIdAndClientCaptureId(STAFF_ID, CLIENT_CAPTURE_ID);
  }

  /** 먼저 커밋된 접수. id 는 DB 가 매기므로 직접 넣는다. */
  private static Capture existingCapture() {
    Capture capture =
        Capture.record(
            STAFF_ID,
            CLIENT_CAPTURE_ID,
            AUDIO_ID,
            TemplateType.ROUNDING,
            Instant.now(),
            null,
            "ward-3");
    ReflectionTestUtils.setField(capture, "id", EXISTING_ID);
    return capture;
  }

  private static CaptureCreateRequest request() {
    return new CaptureCreateRequest(
        CLIENT_CAPTURE_ID,
        Instant.parse("2026-11-03T05:12:30Z"),
        TemplateType.ROUNDING,
        List.of("patient-tag-01"),
        null,
        null,
        new AudioReferenceDto(AUDIO_ID),
        List.of(new UtteranceDto(1, "SPEAKER_1", Speaker.PATIENT, "머리가 아파요.", 0L, 1000L, 0.9)));
  }
}
