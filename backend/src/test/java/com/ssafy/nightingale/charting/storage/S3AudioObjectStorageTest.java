package com.ssafy.nightingale.charting.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.common.storage.S3StorageConfig;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

/**
 * 저장소 설정 검증과 업로드 헤더
 *
 * <ul>
 *   <li>공개 주소가 비어 있으면 서명 없이 기동(의도된 미설정)
 *   <li>값이 틀리면 기동 실패. 운영 중 503 으로 숨기지 않음
 *   <li>서명은 네트워크 없이 계산만 하므로 실제 저장소 없이 확인
 * </ul>
 */
class S3AudioObjectStorageTest {

  private static final String CHECKSUM = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=";
  private static final Duration TTL = Duration.ofMinutes(30);

  /** 업로드와 다른 값. 재생 서명이 playback-url-ttl 을 쓰는지 구분 */
  private static final Duration PLAYBACK_TTL = Duration.ofMinutes(20);

  @Test
  void blankPublicEndpointStartsWithoutSigning() {
    assertThat(storage(storageProps("", TTL, "key", "secret")).canPresignUpload()).isFalse();
  }

  @Test
  void malformedPublicEndpointFailsAtStartup() {
    assertThatThrownBy(() -> storage(storageProps("htps://s3.example.com", TTL, "key", "secret")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("public-endpoint");
    assertThatThrownBy(() -> storage(storageProps("s3.example.com:9000", TTL, "key", "secret")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void nonPositiveTtlFailsAtStartup() {
    assertThatThrownBy(
            () -> storage(storageProps("http://localhost:9000", Duration.ZERO, "key", "secret")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("upload-url-ttl");
  }

  @Test
  void nonPositivePlaybackTtlFailsAtStartup() {
    assertThatThrownBy(
            () ->
                storage(
                    storageProps(
                        "http://localhost:9000", TTL, Duration.ofSeconds(-1), "key", "secret")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("playback-url-ttl");
  }

  @Test
  void accessKeyWithoutSecretFailsAtStartup() {
    assertThatThrownBy(
            () ->
                S3StorageConfig.credentialsProvider(
                    storageProps("http://localhost:9000", TTL, "key", "")))
        .isInstanceOf(IllegalStateException.class);
  }

  /** 앱이 붙일 헤더에는 체크섬·형식만. host·Content-Length 는 HTTP 클라이언트 몫 */
  @Test
  void uploadHeadersLeaveOutClientManagedHeaders() {
    AudioObjectStorage.PresignedUpload upload =
        storage(storageProps("http://192.168.0.10:9000", TTL, "key", "secret"))
            .presignUpload("recordings/a", "audio/mp4", 4096, CHECKSUM);

    assertThat(upload.url().getHost()).isEqualTo("192.168.0.10");
    assertThat(upload.url().getPath()).isEqualTo("/recordings/recordings/a");
    assertThat(upload.headers().keySet())
        .noneMatch(name -> name.equalsIgnoreCase("host") || name.equalsIgnoreCase("content-length"))
        .anyMatch(name -> name.equalsIgnoreCase("x-amz-checksum-sha256"))
        .anyMatch(name -> name.equalsIgnoreCase("content-type"));
  }

  /** 재생 URL 은 공개 주소·path-style 로, 만료는 playback-url-ttl */
  @Test
  void playbackUrlIsSignedOnThePublicEndpointWithThePlaybackTtl() {
    Instant before = Instant.now();
    AudioObjectStorage.PresignedPlayback playback =
        storage(storageProps("http://192.168.0.10:9000", TTL, "key", "secret"))
            .presignPlayback("recordings/a");

    assertThat(playback.url().getHost()).isEqualTo("192.168.0.10");
    assertThat(playback.url().getPath()).isEqualTo("/recordings/recordings/a");
    assertThat(playback.url().getQuery())
        .contains("X-Amz-Expires=" + PLAYBACK_TTL.toSeconds())
        .contains("X-Amz-Signature=")
        .containsPattern("X-Amz-SignedHeaders=host(&|$)");
    assertThat(playback.expiresAt())
        .isBetween(before.plus(PLAYBACK_TTL).minusSeconds(1), Instant.now().plus(PLAYBACK_TTL));
  }

  @Test
  void blankPublicEndpointCannotSignPlayback() {
    assertThatThrownBy(
            () -> storage(storageProps("", TTL, "key", "secret")).presignPlayback("recordings/a"))
        .isInstanceOf(StorageUnavailableException.class);
  }

  @Test
  void deletesTheObjectFromThePrivateEndpoint() {
    S3Client client = mock(S3Client.class);
    NightingaleProperties props =
        new NightingaleProperties(
            null,
            null,
            storageProps("http://localhost:9000", TTL, "key", "secret"),
            null,
            null,
            null,
            null,
            null);
    S3AudioObjectStorage storage = new S3AudioObjectStorage(client, props);

    storage.delete("recordings/a.m4a");

    ArgumentCaptor<DeleteObjectRequest> request =
        ArgumentCaptor.forClass(DeleteObjectRequest.class);
    verify(client).deleteObject(request.capture());
    assertThat(request.getValue().bucket()).isEqualTo("recordings");
    assertThat(request.getValue().key()).isEqualTo("recordings/a.m4a");
  }

  private static S3AudioObjectStorage storage(NightingaleProperties.Storage storage) {
    NightingaleProperties props =
        new NightingaleProperties(null, null, storage, null, null, null, null, null);
    return new S3AudioObjectStorage(mock(S3Client.class), props);
  }

  private static NightingaleProperties.Storage storageProps(
      String publicEndpoint, Duration uploadTtl, String accessKey, String secretKey) {
    return storageProps(publicEndpoint, uploadTtl, PLAYBACK_TTL, accessKey, secretKey);
  }

  private static NightingaleProperties.Storage storageProps(
      String publicEndpoint,
      Duration uploadTtl,
      Duration playbackTtl,
      String accessKey,
      String secretKey) {
    return new NightingaleProperties.Storage(
        true,
        "http://localhost:9000",
        publicEndpoint,
        "ap-northeast-2",
        accessKey,
        secretKey,
        "recordings",
        true,
        false,
        uploadTtl,
        playbackTtl,
        Duration.ofMinutes(1),
        Duration.ofMinutes(1),
        20,
        1,
        100,
        Duration.ofHours(24));
  }
}
