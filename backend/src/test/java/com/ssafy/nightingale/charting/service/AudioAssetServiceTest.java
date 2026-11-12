package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import com.ssafy.nightingale.charting.domain.AudioAsset;
import com.ssafy.nightingale.charting.dto.AudioPlaybackResponse;
import com.ssafy.nightingale.charting.dto.AudioUploadCompleteRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateResponse;
import com.ssafy.nightingale.charting.repository.AudioAssetRepository;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.ObjectHead;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.PresignedPlayback;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage.PresignedUpload;
import com.ssafy.nightingale.charting.storage.StorageUnavailableException;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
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
 * 업로드 발급·완료, 재생 URL 발급의 분기
 *
 * <ul>
 *   <li>실제 RustFS 에서는 만들기 어려운 경우(HEAD 불일치, 체크섬 미반환, 저장소 오류, 전이 경쟁)를 가짜 저장소로 확인
 *   <li>정상 흐름·동시 요청은 AudioUploadApiTest
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class AudioAssetServiceTest {

  private static final String STAFF_ID = "N-001";
  private static final UUID ASSET_ID = UUID.randomUUID();
  private static final UUID CLIENT_UPLOAD_ID = UUID.randomUUID();
  private static final String KEY = "recordings/" + UUID.randomUUID();
  private static final String MIME = "audio/mp4";
  private static final long SIZE = 4096;
  private static final String CHECKSUM = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=";
  private static final String OTHER_CHECKSUM = "LCa0a2j/xo/5m0U8HTBBNBNCLXBkg7+g+YpeiGJm564=";

  @Mock private AudioAssetRepository repository;
  @Mock private AudioAssetWriter writer;
  @Mock private AudioObjectStorage storage;
  @InjectMocks private AudioAssetService service;

  // --- complete ---

  @Test
  void storedObjectThatDiffersMarksFailedAndRejects() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willReturn(Optional.of(new ObjectHead(SIZE + 1, MIME, CHECKSUM)));
    given(
            repository.transition(
                eq(ASSET_ID),
                eq(AudioAssetStatus.UPLOAD_PENDING),
                eq(AudioAssetStatus.FAILED),
                isNull(),
                any()))
        .willReturn(1);

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_AUDIO_UPLOAD_MISMATCH);
  }

  @Test
  void contentTypeParametersAndCaseAreIgnored() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY))
        .willReturn(Optional.of(new ObjectHead(SIZE, "Audio/MP4; charset=binary", CHECKSUM)));
    given(
            repository.transition(
                eq(ASSET_ID),
                eq(AudioAssetStatus.UPLOAD_PENDING),
                eq(AudioAssetStatus.READY),
                eq(15_000L),
                any()))
        .willReturn(1);

    assertThat(service.complete(STAFF_ID, ASSET_ID, completeRequest(null)).status())
        .isEqualTo(AudioAssetStatus.READY);
  }

  /** 체크섬을 못 받으면 불일치로 단정하지 않음. FAILED 로 바꾸지 않고 503 */
  @Test
  void storageWithoutChecksumIsUnavailableAndKeepsPending() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willReturn(Optional.of(new ObjectHead(SIZE, MIME, null)));

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(repository, never()).transition(any(), any(), any(), any(), any());
  }

  /** 크기를 못 받아도 같은 이유로 503. 크기 -1 로 비교하면 영구 FAILED 가 됨 */
  @Test
  void storageWithoutSizeIsUnavailableAndKeepsPending() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willReturn(Optional.of(new ObjectHead(null, MIME, CHECKSUM)));

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(repository, never()).transition(any(), any(), any(), any(), any());
  }

  @Test
  void storageWithoutContentTypeIsUnavailableAndKeepsPending() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willReturn(Optional.of(new ObjectHead(SIZE, null, CHECKSUM)));

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(repository, never()).transition(any(), any(), any(), any(), any());
  }

  @Test
  void storageErrorIsUnavailableAndKeepsPending() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willThrow(new StorageUnavailableException("down"));

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(repository, never()).transition(any(), any(), any(), any(), any());
  }

  @Test
  void missingObjectIsNotUploadedYet() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.head(KEY)).willReturn(Optional.empty());

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_AUDIO_NOT_UPLOADED);
  }

  /** 다른 complete 가 먼저 READY 로 바꿨으면 그 결과로 응답 */
  @Test
  void transitionLostToAnotherRequestAnswersWithTheCurrentState() {
    AudioAsset ready = asset(AudioAssetStatus.READY);
    ReflectionTestUtils.setField(ready, "durationMs", 12_000L);
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)), Optional.of(ready));
    given(storage.head(KEY)).willReturn(Optional.of(new ObjectHead(SIZE, MIME, CHECKSUM)));
    given(repository.transition(any(), any(), any(), any(), any())).willReturn(0);

    assertThat(service.complete(STAFF_ID, ASSET_ID, completeRequest(null)).durationMs())
        .isEqualTo(12_000L);
  }

  /** 요청 체크섬은 상태 분기 전에 비교. READY 라도 다른 체크섬이면 409 */
  @Test
  void anotherChecksumIsRejectedEvenWhenReady() {
    given(repository.findById(ASSET_ID)).willReturn(Optional.of(asset(AudioAssetStatus.READY)));

    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(OTHER_CHECKSUM)),
        ErrorCode.CHARTING_AUDIO_UPLOAD_MISMATCH);
    verify(storage, never()).head(anyString());
  }

  @Test
  void anotherNurseCannotComplete() {
    given(repository.findById(ASSET_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));

    assertError(
        () -> service.complete("N-999", ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_AUDIO_NOT_OWNED);
  }

  // --- 발급 ---

  /** 새 요청은 저장 전에 서명 가능 여부 확인. 서명 못 하면 PENDING 행을 남기지 않음 */
  @Test
  void withoutPublicEndpointNothingIsStored() {
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.empty());
    given(storage.canPresignUpload()).willReturn(false);

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(writer, never()).create(anyString(), any());
  }

  /** 동시 요청에 져서 충돌 → 이긴 자산으로 다시 서명 */
  @Test
  void conflictWithAWinnerReissuesItsUrl() {
    given(storage.canPresignUpload()).willReturn(true);
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.empty(), Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(writer.create(anyString(), any())).willThrow(new DataIntegrityViolationException("uk"));
    given(storage.presignUpload(KEY, MIME, SIZE, CHECKSUM))
        .willReturn(
            new PresignedUpload(
                URI.create("http://s3/u"), Instant.now(), Map.of("content-type", MIME)));

    AudioUploadCreateResponse response = service.issueUpload(STAFF_ID, createRequest(SIZE));

    assertThat(response.audioAssetId()).isEqualTo(ASSET_ID);
    assertThat(response.status()).isEqualTo(AudioAssetStatus.UPLOAD_PENDING);
  }

  /** 다시 조회해도 없으면 같은 업로드 ID 충돌이 아님 → 숨기지 않음 */
  @Test
  void conflictWithoutAWinnerIsNotHidden() {
    DataIntegrityViolationException conflict = new DataIntegrityViolationException("other");
    given(storage.canPresignUpload()).willReturn(true);
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.empty());
    given(writer.create(anyString(), any())).willThrow(conflict);

    assertThatThrownBy(() -> service.issueUpload(STAFF_ID, createRequest(SIZE))).isSameAs(conflict);
  }

  /** READY 재요청은 서명이 필요 없어 공개 주소가 없어도 상태를 돌려줌 */
  @Test
  void readyReissueDoesNotNeedThePublicEndpoint() {
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.READY)));

    AudioUploadCreateResponse response = service.issueUpload(STAFF_ID, createRequest(SIZE));

    assertThat(response.status()).isEqualTo(AudioAssetStatus.READY);
    assertThat(response.uploadUrl()).isNull();
    verify(storage, never()).canPresignUpload();
  }

  @Test
  void failedReissueIsRejectedWithoutThePublicEndpoint() {
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.FAILED)));

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)), ErrorCode.CHARTING_AUDIO_FAILED);
    verify(storage, never()).canPresignUpload();
  }

  @Test
  void deletedUploadCannotBeReissuedOrCompleted() {
    AudioAsset deleted = asset(AudioAssetStatus.DELETED);
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(deleted));
    given(repository.findById(ASSET_ID)).willReturn(Optional.of(deleted));

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)), ErrorCode.CHARTING_AUDIO_DELETED);
    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_AUDIO_DELETED);
    verify(storage, never()).canPresignUpload();
    verify(storage, never()).head(anyString());
  }

  @Test
  void unusedExpiredUploadHasASeparateRecoverableCode() {
    AudioAsset expired = asset(AudioAssetStatus.DELETED);
    ReflectionTestUtils.setField(expired, "deletedBy", AudioAsset.UNUSED_DELETED_BY);
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(expired));
    given(repository.findById(ASSET_ID)).willReturn(Optional.of(expired));

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)), ErrorCode.CHARTING_AUDIO_EXPIRED);
    assertError(
        () -> service.complete(STAFF_ID, ASSET_ID, completeRequest(null)),
        ErrorCode.CHARTING_AUDIO_EXPIRED);
    verify(storage, never()).canPresignUpload();
    verify(storage, never()).head(anyString());
  }

  @Test
  void pendingReissueWithoutPublicEndpointIsUnavailable() {
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.canPresignUpload()).willReturn(false);

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
    verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), anyString());
  }

  @Test
  void sameUploadIdWithAnotherSizeIsReused() {
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE + 1)),
        ErrorCode.CHARTING_AUDIO_UPLOAD_ID_REUSED);
  }

  @Test
  void presignFailureIsUnavailable() {
    given(storage.canPresignUpload()).willReturn(true);
    given(repository.findByOwnerStaffIdAndClientUploadId(STAFF_ID, CLIENT_UPLOAD_ID))
        .willReturn(Optional.of(asset(AudioAssetStatus.UPLOAD_PENDING)));
    given(storage.presignUpload(KEY, MIME, SIZE, CHECKSUM))
        .willThrow(new StorageUnavailableException("no endpoint"));

    assertError(
        () -> service.issueUpload(STAFF_ID, createRequest(SIZE)),
        ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
  }

  // --- playback ---

  /** 소유자 검사 없음. 다른 간호사가 올린 음성도 같은 경로로 발급 */
  @Test
  void readyAudioGetsAPlaybackUrlWithoutAnOwnerCheck() {
    URI url = URI.create("http://localhost:9000/recordings/" + KEY + "?X-Amz-Signature=x");
    Instant expiresAt = Instant.now().plusSeconds(1800);
    given(repository.findById(ASSET_ID)).willReturn(Optional.of(asset(AudioAssetStatus.READY)));
    given(storage.presignPlayback(KEY)).willReturn(new PresignedPlayback(url, expiresAt));

    AudioPlaybackResponse response = service.issuePlayback(ASSET_ID);

    assertThat(response.playbackUrl()).isEqualTo(url);
    assertThat(response.expiresAt()).isEqualTo(expiresAt);
  }

  @Test
  void unknownAudioHasNoPlaybackUrl() {
    given(repository.findById(ASSET_ID)).willReturn(Optional.empty());

    assertError(() -> service.issuePlayback(ASSET_ID), ErrorCode.CHARTING_AUDIO_NOT_FOUND);
    verify(storage, never()).presignPlayback(anyString());
  }

  @Test
  void audioThatIsNotReadyIsNotPlayable() {
    for (AudioAssetStatus status : AudioAssetStatus.values()) {
      if (status == AudioAssetStatus.READY) {
        continue;
      }
      given(repository.findById(ASSET_ID)).willReturn(Optional.of(asset(status)));

      assertError(() -> service.issuePlayback(ASSET_ID), ErrorCode.CHARTING_AUDIO_NOT_PLAYABLE);
    }
    verify(storage, never()).presignPlayback(anyString());
  }

  @Test
  void playbackSigningFailureIsStorageUnavailable() {
    given(repository.findById(ASSET_ID)).willReturn(Optional.of(asset(AudioAssetStatus.READY)));
    given(storage.presignPlayback(KEY)).willThrow(new StorageUnavailableException("미설정"));

    assertError(() -> service.issuePlayback(ASSET_ID), ErrorCode.CHARTING_STORAGE_UNAVAILABLE);
  }

  // --- 도움 메서드 ---

  private static AudioAsset asset(AudioAssetStatus status) {
    AudioAsset asset = AudioAsset.pending(STAFF_ID, CLIENT_UPLOAD_ID, KEY, MIME, SIZE, CHECKSUM);
    ReflectionTestUtils.setField(asset, "id", ASSET_ID);
    ReflectionTestUtils.setField(asset, "status", status);
    if (status == AudioAssetStatus.READY) {
      ReflectionTestUtils.setField(asset, "durationMs", 15_000L);
    }
    return asset;
  }

  private static AudioUploadCreateRequest createRequest(long size) {
    return new AudioUploadCreateRequest(CLIENT_UPLOAD_ID, MIME, size, CHECKSUM);
  }

  private static AudioUploadCompleteRequest completeRequest(String checksum) {
    return new AudioUploadCompleteRequest(checksum, 15_000L);
  }

  private static void assertError(
      org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode expected) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
  }
}
