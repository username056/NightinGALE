package com.ssafy.nightingale.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** 로컬 compose RustFS가 체크섬을 서명한 presigned PUT을 실제로 검사하는지 확인한다(S15P31C101-548). */
@EnabledIfEnvironmentVariable(named = "NIGHTINGALE_RUN_RUSTFS_CHECKSUM_TEST", matches = "(?i)true")
class RustFsChecksumPresignedPutTest {

  private static final String CHECKSUM_HEADER = "x-amz-checksum-sha256";

  @Test
  void presignedPutEnforcesTheSignedSha256Checksum() throws Exception {
    URI endpoint = URI.create(env("S3_ENDPOINT", "http://localhost:9000"));
    String accessKey = env("S3_ACCESS_KEY", "nightingale");
    String secretKey = env("S3_SECRET_KEY", "nightingale123");
    String bucket = env("S3_BUCKET", "recordings");
    String key = "checksum-probe/" + UUID.randomUUID() + ".m4a";
    byte[] original = testBytes();
    byte[] tampered = Arrays.copyOf(original, original.length);
    tampered[0] ^= 1;
    String checksum =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(original));

    StaticCredentialsProvider credentials =
        StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
    S3Configuration s3Configuration =
        S3Configuration.builder().pathStyleAccessEnabled(true).build();

    try (S3Client s3 =
            S3Client.builder()
                .endpointOverride(endpoint)
                .region(Region.AP_NORTHEAST_2)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Configuration)
                .build();
        S3Presigner presigner =
            S3Presigner.builder()
                .endpointOverride(endpoint)
                .region(Region.AP_NORTHEAST_2)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Configuration)
                .build()) {
      ensureBucket(s3, bucket);
      PresignedPutObjectRequest signed = presign(presigner, bucket, key, original.length, checksum);

      assertThat(signed.signedHeaders().keySet())
          .anyMatch(name -> name.equalsIgnoreCase(CHECKSUM_HEADER));

      HttpClient http = HttpClient.newHttpClient();
      HttpResponse<String> accepted = put(http, signed, original, true);
      assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);

      // complete 대조의 전제(S15P31C101-541): HEAD 가 저장된 SHA-256 을 돌려줘야 함
      HeadObjectResponse head =
          s3.headObject(b -> b.bucket(bucket).key(key).checksumMode(ChecksumMode.ENABLED));
      assertThat(head.contentLength()).isEqualTo((long) original.length);
      assertThat(head.contentType()).isEqualTo("audio/mp4");
      assertThat(head.checksumSHA256()).as("HEAD 체크섬 반환").isEqualTo(checksum);

      HttpResponse<String> badDigest = put(http, signed, tampered, true);
      assertThat(badDigest.statusCode()).as(badDigest.body()).isIn(400, 403);

      HttpResponse<String> missingChecksum = put(http, signed, original, false);
      assertThat(missingChecksum.statusCode()).as(missingChecksum.body()).isEqualTo(403);

      System.out.printf(
          "RustFS presigned PUT: normal=%d, tampered=%d, missing-checksum=%d%n",
          accepted.statusCode(), badDigest.statusCode(), missingChecksum.statusCode());

      assertThat(s3.getObjectAsBytes(b -> b.bucket(bucket).key(key)).asByteArray())
          .as("거절된 PUT이 먼저 저장한 정상 객체를 덮어쓰면 안 된다")
          .isEqualTo(original);

      s3.deleteObject(b -> b.bucket(bucket).key(key));
    }
  }

  private static PresignedPutObjectRequest presign(
      S3Presigner presigner, String bucket, String key, long size, String checksum) {
    PutObjectRequest put =
        PutObjectRequest.builder()
            .bucket(bucket)
            .key(key)
            .contentType("audio/mp4")
            .contentLength(size)
            .checksumSHA256(checksum)
            .build();
    return presigner.presignPutObject(
        PutObjectPresignRequest.builder()
            .signatureDuration(Duration.ofMinutes(30))
            .putObjectRequest(put)
            .build());
  }

  private static HttpResponse<String> put(
      HttpClient http, PresignedPutObjectRequest signed, byte[] body, boolean includeChecksum)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(signed.url().toURI())
            .PUT(HttpRequest.BodyPublishers.ofByteArray(body));
    signed
        .signedHeaders()
        .forEach(
            (name, values) -> {
              if (name.equalsIgnoreCase("host") || name.equalsIgnoreCase("content-length")) {
                return;
              }
              if (includeChecksum || !name.equalsIgnoreCase(CHECKSUM_HEADER)) {
                values.forEach(value -> request.header(name, value));
              }
            });
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static void ensureBucket(S3Client s3, String bucket) {
    try {
      s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
    } catch (S3Exception e) {
      if (e.statusCode() != 404) {
        throw e;
      }
      s3.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
    }
  }

  private static byte[] testBytes() throws Exception {
    String file = System.getenv("NIGHTINGALE_RUSTFS_TEST_FILE");
    if (file == null || file.isBlank()) {
      return "nightingale-rustfs-checksum-probe".getBytes(StandardCharsets.UTF_8);
    }
    return Files.readAllBytes(Path.of(file));
  }

  private static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value;
  }
}
