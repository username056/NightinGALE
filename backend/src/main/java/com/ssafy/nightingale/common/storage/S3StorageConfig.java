package com.ssafy.nightingale.common.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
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
        S3Client.builder().region(Region.of(storage.region())).forcePathStyle(storage.pathStyle());
    if (StringUtils.hasText(storage.endpoint())) {
      builder.endpointOverride(URI.create(storage.endpoint()));
    }
    if (StringUtils.hasText(storage.accessKey())) {
      builder.credentialsProvider(
          StaticCredentialsProvider.create(
              AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())));
    } else {
      builder.credentialsProvider(DefaultCredentialsProvider.builder().build());
    }
    return builder.build();
  }
}
