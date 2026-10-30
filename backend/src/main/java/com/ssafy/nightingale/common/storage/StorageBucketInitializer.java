package com.ssafy.nightingale.common.storage;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

/**
 * 기동 시 버킷이 없으면 만든다. 로컬과 서버의 RustFS 를 처음 올렸을 때 바로 쓸 수 있게 하기 위한 것이며, {@code
 * nightingale.storage.create-bucket=true} 일 때만 동작한다(local·prod 프로파일). 저장소에 못 붙어도 서버 기동은 막지 않는다.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnBean(S3Client.class)
@ConditionalOnProperty(prefix = "nightingale.storage", name = "create-bucket", havingValue = "true")
public class StorageBucketInitializer implements ApplicationRunner {

  private final S3Client s3Client;
  private final NightingaleProperties props;

  @Override
  public void run(ApplicationArguments args) {
    String bucket = props.storage().bucket();
    try {
      s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
      log.info("storage bucket ready: {}", bucket);
    } catch (NoSuchBucketException e) {
      s3Client.createBucket(b -> b.bucket(bucket));
      log.info("storage bucket created: {}", bucket);
    } catch (RuntimeException e) {
      log.warn(
          "storage not reachable at {} ({}). 녹음 업로드 전까지는 영향 없음",
          props.storage().endpoint(),
          e.getMessage());
    }
  }
}
