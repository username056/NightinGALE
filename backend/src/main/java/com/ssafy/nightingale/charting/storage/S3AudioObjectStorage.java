package com.ssafy.nightingale.charting.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.common.storage.S3StorageConfig;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * RustFS(S3 호환) 구현
 *
 * <ul>
 *   <li>조회(HEAD)는 내부 주소 {@code endpoint} 의 {@link S3Client}
 *   <li>서명은 공개 주소 {@code publicEndpoint} 의 {@link S3Presigner}. 서명에 host 가 들어가 내부 주소로 대신 서명 불가
 *   <li>Presigner 는 S3Client 의 path-style 설정을 읽지 않아 따로 켬. 안 켜면 버킷이 서브도메인으로 들어가 IP 주소에서 실패
 *   <li>공개 주소가 비어 있으면 Presigner 없이 기동. 업로드·재생 URL 발급만 실패
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class S3AudioObjectStorage implements AudioObjectStorage, DisposableBean {

  /** host 는 접속 주소로, Content-Length 는 본문 크기로 HTTP 클라이언트가 자동 설정 */
  private static final List<String> CLIENT_MANAGED_HEADERS = List.of("host", "content-length");

  private final S3Client s3Client;
  private final NightingaleProperties.Storage storage;
  private final S3Presigner presigner;

  public S3AudioObjectStorage(S3Client s3Client, NightingaleProperties props) {
    this.s3Client = s3Client;
    this.storage = props.storage();
    requirePositive("upload-url-ttl", storage.uploadUrlTtl());
    requirePositive("playback-url-ttl", storage.playbackUrlTtl());
    this.presigner = createPresigner(storage);
  }

  /**
   * 서명기 생성
   *
   * <ul>
   *   <li>공개 주소가 비어 있으면 서명기 없이 기동(의도된 미설정). 업로드·재생 URL 발급만 503
   *   <li>값이 있는데 형식이 틀리면 기동 실패. 오타를 운영 중 503 으로 숨기지 않고 배포 때 드러냄
   * </ul>
   */
  private static S3Presigner createPresigner(NightingaleProperties.Storage storage) {
    if (!StringUtils.hasText(storage.publicEndpoint())) {
      log.warn(
          "nightingale.storage.public-endpoint(S3_PUBLIC_ENDPOINT) 미설정. 음성 업로드·재생 URL 발급은 503");
      return null;
    }
    return S3Presigner.builder()
        .region(Region.of(storage.region()))
        .endpointOverride(publicEndpointOf(storage.publicEndpoint()))
        .credentialsProvider(S3StorageConfig.credentialsProvider(storage))
        .serviceConfiguration(
            S3Configuration.builder().pathStyleAccessEnabled(storage.pathStyle()).build())
        .build();
  }

  /** http·https 절대 주소이고 호스트가 있어야 함. 아니면 기동 실패 */
  static URI publicEndpointOf(String value) {
    URI uri;
    try {
      uri = new URI(value.trim());
    } catch (URISyntaxException e) {
      throw invalidSetting("nightingale.storage.public-endpoint", value, e);
    }
    String scheme = uri.getScheme();
    if (scheme == null
        || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
        || uri.getHost() == null) {
      throw invalidSetting("nightingale.storage.public-endpoint", value, null);
    }
    return uri;
  }

  private static void requirePositive(String name, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw invalidSetting("nightingale.storage." + name, String.valueOf(value), null);
    }
  }

  private static IllegalStateException invalidSetting(String name, String value, Throwable cause) {
    return new IllegalStateException(name + " 설정이 올바르지 않습니다: " + value, cause);
  }

  @Override
  public boolean canPresignUpload() {
    return presigner != null;
  }

  @Override
  public PresignedUpload presignUpload(
      String objectKey, String mimeType, long sizeBytes, String checksum) {
    if (presigner == null) {
      throw new StorageUnavailableException("저장소 공개 주소(S3_PUBLIC_ENDPOINT) 미설정");
    }
    PutObjectRequest put =
        PutObjectRequest.builder()
            .bucket(storage.bucket())
            .key(objectKey)
            .contentType(mimeType)
            .contentLength(sizeBytes)
            .checksumSHA256(checksum)
            .build();
    try {
      PresignedPutObjectRequest signed =
          presigner.presignPutObject(
              PutObjectPresignRequest.builder()
                  .signatureDuration(storage.uploadUrlTtl())
                  .putObjectRequest(put)
                  .build());
      return new PresignedUpload(toUri(signed.url()), signed.expiration(), appHeaders(signed));
    } catch (SdkException e) {
      // 자격 증명 조회 실패 등. 500 대신 503(자산 상태 그대로, 재시도 가능)
      throw new StorageUnavailableException("업로드 URL 서명 실패", e);
    }
  }

  /** 서명된 헤더 중 앱이 직접 붙여야 하는 것만. 값이 여럿이면 쉼표로 이음 */
  private static Map<String, String> appHeaders(PresignedPutObjectRequest signed) {
    Map<String, String> headers = new LinkedHashMap<>();
    signed
        .signedHeaders()
        .forEach(
            (name, values) -> {
              if (!CLIENT_MANAGED_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                headers.put(name, String.join(",", values));
              }
            });
    return Map.copyOf(headers);
  }

  @Override
  public PresignedPlayback presignPlayback(String objectKey) {
    if (presigner == null) {
      throw new StorageUnavailableException("저장소 공개 주소(S3_PUBLIC_ENDPOINT) 미설정");
    }
    GetObjectRequest get =
        GetObjectRequest.builder().bucket(storage.bucket()).key(objectKey).build();
    try {
      PresignedGetObjectRequest signed =
          presigner.presignGetObject(
              GetObjectPresignRequest.builder()
                  .signatureDuration(storage.playbackUrlTtl())
                  .getObjectRequest(get)
                  .build());
      return new PresignedPlayback(toUri(signed.url()), signed.expiration());
    } catch (SdkException e) {
      // 자격 증명 조회 실패 등. 500 대신 503
      throw new StorageUnavailableException("재생 URL 서명 실패", e);
    }
  }

  private static URI toUri(URL url) {
    try {
      return url.toURI();
    } catch (URISyntaxException e) {
      throw new IllegalStateException("서명된 URL 형식 오류", e);
    }
  }

  @Override
  public Optional<ObjectHead> head(String objectKey) {
    try {
      HeadObjectResponse head =
          s3Client.headObject(
              b -> b.bucket(storage.bucket()).key(objectKey).checksumMode(ChecksumMode.ENABLED));
      return Optional.of(
          new ObjectHead(head.contentLength(), head.contentType(), head.checksumSHA256()));
    } catch (NoSuchKeyException e) {
      return Optional.empty();
    } catch (S3Exception e) {
      // HEAD 응답은 본문이 없어 404 가 NoSuchKey 로 안 바뀔 때가 있음
      if (e.statusCode() == 404) {
        return Optional.empty();
      }
      throw new StorageUnavailableException("저장소 객체 조회 실패: " + e.statusCode(), e);
    } catch (SdkException e) {
      throw new StorageUnavailableException("저장소 연결 실패", e);
    }
  }

  @Override
  public Optional<byte[]> download(String objectKey) {
    try {
      return Optional.of(
          s3Client.getObjectAsBytes(b -> b.bucket(storage.bucket()).key(objectKey)).asByteArray());
    } catch (NoSuchKeyException e) {
      return Optional.empty();
    } catch (S3Exception e) {
      if (e.statusCode() == 404) {
        return Optional.empty();
      }
      throw new StorageUnavailableException("저장소 객체 읽기 실패: " + e.statusCode(), e);
    } catch (SdkException e) {
      throw new StorageUnavailableException("저장소 연결 실패", e);
    }
  }

  @Override
  public void delete(String objectKey) {
    try {
      s3Client.deleteObject(
          DeleteObjectRequest.builder().bucket(storage.bucket()).key(objectKey).build());
    } catch (S3Exception e) {
      if (e.statusCode() == 404) {
        return;
      }
      throw new StorageUnavailableException("저장소 객체 삭제 실패: " + e.statusCode(), e);
    } catch (SdkException e) {
      throw new StorageUnavailableException("저장소 연결 실패", e);
    }
  }

  @Override
  public void destroy() {
    if (presigner != null) {
      presigner.close();
    }
  }
}
