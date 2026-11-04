package com.ssafy.nightingale.charting.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.common.storage.S3StorageConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;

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

  private static S3AudioObjectStorage storage(NightingaleProperties.Storage storage) {
    NightingaleProperties props =
        new NightingaleProperties(null, null, storage, null, null, null, null, null);
    return new S3AudioObjectStorage(mock(S3Client.class), props);
  }

  private static NightingaleProperties.Storage storageProps(
      String publicEndpoint, Duration uploadTtl, String accessKey, String secretKey) {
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
        Duration.ofMinutes(5));
  }
}
