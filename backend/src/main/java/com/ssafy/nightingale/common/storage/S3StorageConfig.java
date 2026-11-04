package com.ssafy.nightingale.common.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * 객체 저장소 클라이언트. 차팅 녹음 파일(F2: 음성은 저장소에, DB 에는 키만)에 쓴다.
 *
 * <p>로컬은 compose.yaml 의 MinIO(path-style, 고정 키), 운영은 {@code nightingale.storage.*} 환경 변수로 바꾼다.
 */
@Configuration
@ConditionalOnProperty(
    prefix = "nightingale.storage",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class S3StorageConfig {

  @Bean
  S3Client s3Client(NightingaleProperties props) {
    NightingaleProperties.Storage storage = props.storage();
    var builder =
        S3Client.builder()
            .region(Region.of(storage.region()))
            .forcePathStyle(storage.pathStyle())
            .credentialsProvider(credentialsProvider(storage))
            // SDK 2.30+ 기본값은 요청마다 CRC32 를 붙임 → S3 호환 저장소에서 거절될 수 있어 필요한 때만
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
    if (StringUtils.hasText(storage.endpoint())) {
      builder.endpointOverride(URI.create(storage.endpoint()));
    }
    return builder.build();
  }

  /**
   * 자격 증명
   *
   * <ul>
   *   <li>accessKey 있으면 고정 키
   *   <li>없으면 AWS 기본 자격 증명 체인
   *   <li>accessKey·secretKey 중 하나만 있으면 기동 실패(설정 실수를 배포 때 드러냄)
   *   <li>업로드·재생 URL 서명기(차팅)도 같은 값 사용
   * </ul>
   */
  public static AwsCredentialsProvider credentialsProvider(NightingaleProperties.Storage storage) {
    if (StringUtils.hasText(storage.accessKey()) != StringUtils.hasText(storage.secretKey())) {
      throw new IllegalStateException(
          "nightingale.storage.access-key 와 secret-key 는 둘 다 넣거나 둘 다 비워야 합니다.");
    }
    if (StringUtils.hasText(storage.accessKey())) {
      return StaticCredentialsProvider.create(
          AwsBasicCredentials.create(storage.accessKey(), storage.secretKey()));
    }
    return DefaultCredentialsProvider.builder().build();
  }
}
