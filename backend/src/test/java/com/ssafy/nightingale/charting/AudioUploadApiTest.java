package com.ssafy.nightingale.charting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.charting.dto.AudioUploadCompleteRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateRequest;
import com.ssafy.nightingale.charting.dto.AudioUploadCreateResponse;
import com.ssafy.nightingale.charting.service.AudioAssetService;
import com.ssafy.nightingale.charting.storage.AudioObjectStorage;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * CHT-01 원본 음성 업로드 발급·완료, 재생 URL
 *
 * <ul>
 *   <li>compose 와 같은 RustFS 이미지에 실제로 서명 URL 로 PUT
 *   <li>동시 요청·커밋 결과를 봐야 해서 {@code @Transactional} 없음. 만든 행은 {@code T541-} 직원 ID 로 모아 지움
 *   <li>Docker 필요(PostgreSQL·RustFS)
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AudioUploadApiTest {

  private static final String ACCESS_KEY = "nightingale";
  private static final String SECRET_KEY = "nightingale123";
  private static final String BUCKET = "recordings";
  private static final String STAFF_PREFIX = "T541-";
  private static final String MIME = "audio/mp4";
  private static final long DURATION_MS = 15_000;
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  /** compose.yaml 과 같은 이미지. 볼륨 대신 tmpfs(권한 1777)라 이미지의 실행 UID 와 상관없음 */
  private static final GenericContainer<?> RUSTFS =
      new GenericContainer<>(DockerImageName.parse("rustfs/rustfs:1.0.3"))
          .withEnv("RUSTFS_VOLUMES", "/data")
          .withEnv("RUSTFS_ADDRESS", "0.0.0.0:9000")
          .withEnv("RUSTFS_ACCESS_KEY", ACCESS_KEY)
          .withEnv("RUSTFS_SECRET_KEY", SECRET_KEY)
          .withTmpFs(Map.of("/data", "rw,mode=1777", "/logs", "rw,mode=1777"))
          .withExposedPorts(9000)
          .waitingFor(Wait.forHttp("/health").forPort(9000).forStatusCode(200));

  static {
    RUSTFS.start();
  }

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    String endpoint = "http://" + RUSTFS.getHost() + ":" + RUSTFS.getMappedPort(9000);
    registry.add("nightingale.storage.enabled", () -> "true");
    registry.add("nightingale.storage.endpoint", () -> endpoint);
    registry.add("nightingale.storage.public-endpoint", () -> endpoint);
    registry.add("nightingale.storage.access-key", () -> ACCESS_KEY);
    registry.add("nightingale.storage.secret-key", () -> SECRET_KEY);
    registry.add("nightingale.storage.bucket", () -> BUCKET);
  }

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TokenService tokenService;
  @Autowired private AudioAssetService audioAssetService;
  @Autowired private AudioObjectStorage storage;
  @Autowired private S3Client s3Client;
  @Autowired private NightingaleProperties props;

  private MockMvc mockMvc;
  private String staffId;
  private String token;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    staffId = STAFF_PREFIX + UUID.randomUUID();
    token = tokenOf(staffId);
    ensureBucket();
  }

  @AfterEach
  void cleanUp() {
    String captures = "SELECT id FROM capture WHERE staff_id LIKE '" + STAFF_PREFIX + "%'";
    jdbcTemplate.update("DELETE FROM utterance WHERE capture_id IN (" + captures + ")");
    jdbcTemplate.update("DELETE FROM capture_candidate_tag WHERE capture_id IN (" + captures + ")");
    jdbcTemplate.update("DELETE FROM capture WHERE staff_id LIKE ?", STAFF_PREFIX + "%");
    jdbcTemplate.update("DELETE FROM audio_asset WHERE owner_staff_id LIKE ?", STAFF_PREFIX + "%");
  }

  // --- 완료 기준 흐름 ---

  @Test
  void uploadedAudioBecomesReadyAndCanBeCaptured() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    assertThat(issued.get("status").asString()).isEqualTo("UPLOAD_PENDING");
    assertThat(issued.get("uploadHeaders").properties())
        .extracting(Map.Entry::getKey)
        .noneMatch(
            name -> name.equalsIgnoreCase("content-length") || name.equalsIgnoreCase("host"));
    String audioAssetId = issued.get("audioAssetId").asString();

    assertThat(put(issued, file)).isEqualTo(200);
    complete(audioAssetId, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("READY"))
        .andExpect(jsonPath("$.durationMs").value(DURATION_MS));

    mockMvc
        .perform(
            post("/api/captures")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(captureBody(audioAssetId)))
        .andExpect(status().isAccepted());
  }

  /** 완료 검증의 전제. 저장소가 HEAD 에 SHA-256 을 돌려줘야 대조 가능 */
  @Test
  void storageReturnsTheStoredSha256OnHead() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    assertThat(put(issued, file)).isEqualTo(200);

    String objectKey =
        jdbcTemplate.queryForObject(
            "SELECT object_key FROM audio_asset WHERE id = ?::uuid",
            String.class,
            issued.get("audioAssetId").asString());
    AudioObjectStorage.ObjectHead head = storage.head(objectKey).orElseThrow();

    assertThat(head.sizeBytes()).isEqualTo(file.length);
    assertThat(head.contentType()).isEqualTo(MIME);
    assertThat(head.checksumSha256()).isEqualTo(sha256(file));
  }

  /** A안의 전제. 서명된 체크섬과 다른 내용(같은 크기)은 저장소가 거절하고 아무것도 남기지 않음 */
  @Test
  void storageRejectsDifferentContentOfTheSameSize() throws Exception {
    byte[] file = randomAudio();
    byte[] tampered = file.clone();
    tampered[0] ^= 1;
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));

    assertThat(put(issued, tampered)).isIn(400, 403);
    complete(issued.get("audioAssetId").asString(), null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_UPLOADED"));
  }

  // --- complete ---

  @Test
  void completeBeforeUploadIsConflictAndCanBeRetried() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    String audioAssetId = issued.get("audioAssetId").asString();

    complete(audioAssetId, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_UPLOADED"));
    assertThat(statusOf(audioAssetId)).isEqualTo("UPLOAD_PENDING");

    assertThat(put(issued, file)).isEqualTo(200);
    complete(audioAssetId, null).andExpect(status().isOk());
  }

  @Test
  void readyAssetWithAnotherChecksumIsMismatch() throws Exception {
    byte[] file = randomAudio();
    String audioAssetId = uploadReady(file);

    complete(audioAssetId, sha256(randomAudio()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_UPLOAD_MISMATCH"));
    assertThat(statusOf(audioAssetId)).isEqualTo("READY");
  }

  /** 다시 보낸 durationMs 는 무시하고 처음 값 유지 */
  @Test
  void completingAgainReturnsTheFirstResult() throws Exception {
    byte[] file = randomAudio();
    String audioAssetId = uploadReady(file);

    mockMvc
        .perform(
            post("/api/audio-assets/" + audioAssetId + "/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"durationMs\": 999}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.durationMs").value(DURATION_MS));
  }

  @Test
  void anotherNurseCannotCompleteMyAudio() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    assertThat(put(issued, file)).isEqualTo(200);

    mockMvc
        .perform(
            post("/api/audio-assets/" + issued.get("audioAssetId").asString() + "/complete")
                .header("Authorization", "Bearer " + tokenOf(STAFF_PREFIX + UUID.randomUUID()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"durationMs\": " + DURATION_MS + "}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_OWNED"));
  }

  @Test
  void concurrentCompletesAllSeeReady() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    assertThat(put(issued, file)).isEqualTo(200);
    UUID audioAssetId = UUID.fromString(issued.get("audioAssetId").asString());

    List<Outcome<?>> outcomes =
        runTogether(
            8,
            () ->
                audioAssetService.complete(
                    staffId, audioAssetId, new AudioUploadCompleteRequest(null, DURATION_MS)));

    assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull());
    assertThat(statusOf(audioAssetId.toString())).isEqualTo("READY");
  }

  // --- 발급 재요청 ---

  @Test
  void reissuingAPendingUploadReturnsTheSameAssetWithANewUrl() throws Exception {
    ObjectNode body = request(randomAudio());

    JsonNode first = body(issue(body).andExpect(status().isOk()));
    JsonNode second = body(issue(body).andExpect(status().isOk()));

    assertThat(second.get("audioAssetId")).isEqualTo(first.get("audioAssetId"));
    assertThat(second.get("status").asString()).isEqualTo("UPLOAD_PENDING");
    assertThat(second.get("uploadUrl").isNull()).isFalse();
    assertThat(assetCountOf(staffId)).isEqualTo(1);
  }

  @Test
  void reissuingAReadyUploadReturnsOnlyTheStatus() throws Exception {
    byte[] file = randomAudio();
    ObjectNode body = request(file);
    JsonNode issued = body(issue(body).andExpect(status().isOk()));
    assertThat(put(issued, file)).isEqualTo(200);
    complete(issued.get("audioAssetId").asString(), null).andExpect(status().isOk());

    JsonNode reissued = body(issue(body).andExpect(status().isOk()));
    assertThat(reissued.get("status").asString()).isEqualTo("READY");
    assertThat(reissued.path("uploadUrl").isMissingNode() || reissued.get("uploadUrl").isNull())
        .isTrue();
    assertThat(
            reissued.path("uploadHeaders").isMissingNode()
                || reissued.get("uploadHeaders").isNull())
        .isTrue();
  }

  @Test
  void sameUploadIdWithAnotherSizeIsRejected() throws Exception {
    ObjectNode body = request(randomAudio());
    issue(body).andExpect(status().isOk());

    ObjectNode changed = body.deepCopy();
    changed.put("sizeBytes", body.get("sizeBytes").asLong() + 1);
    issue(changed)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_UPLOAD_ID_REUSED"));
  }

  @Test
  void failedAssetMustStartOverWithANewUploadId() throws Exception {
    ObjectNode body = request(randomAudio());
    JsonNode issued = body(issue(body).andExpect(status().isOk()));
    jdbcTemplate.update(
        "UPDATE audio_asset SET status = 'FAILED' WHERE id = ?::uuid",
        issued.get("audioAssetId").asString());

    issue(body)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_FAILED"));
  }

  @Test
  void concurrentIssuesWithTheSameIdMakeOneAsset() throws Exception {
    byte[] file = randomAudio();
    AudioUploadCreateRequest request =
        new AudioUploadCreateRequest(UUID.randomUUID(), MIME, (long) file.length, sha256(file));

    List<Outcome<?>> outcomes =
        runTogether(8, () -> audioAssetService.issueUpload(staffId, request));

    assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull());
    assertThat(outcomes)
        .extracting(o -> ((AudioUploadCreateResponse) o.value()).audioAssetId())
        .containsOnly(((AudioUploadCreateResponse) outcomes.get(0).value()).audioAssetId());
    assertThat(assetCountOf(staffId)).isEqualTo(1);
  }

  @Test
  void checksumIsRequired() throws Exception {
    ObjectNode body = request(randomAudio());
    body.remove("checksum");

    issue(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
  }

  // --- 재생 URL. test 프로파일은 permit-all=true 체인 ---

  /** 소유자 제한 없음. 받은 URL 로 저장소에서 바로 받고, 플레이어처럼 구간 요청(Range)도 됨 */
  @Test
  void anotherNurseCanPlayReadyAudioIncludingRanges() throws Exception {
    byte[] file = randomAudio();
    String audioAssetId = uploadReady(file);
    Instant before = Instant.now();

    JsonNode playback =
        body(
            playback(audioAssetId, tokenOf(STAFF_PREFIX + UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store"))));

    assertThat(playback.has("objectKey")).isFalse();
    Duration ttl = props.storage().playbackUrlTtl();
    assertThat(Instant.parse(playback.get("expiresAt").asString()))
        .isBetween(before.plus(ttl).minusSeconds(1), Instant.now().plus(ttl));
    URI url = URI.create(playback.get("playbackUrl").asString());

    HttpResponse<byte[]> whole =
        HTTP.send(
            HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    assertThat(whole.statusCode()).isEqualTo(200);
    assertThat(whole.body()).isEqualTo(file);

    HttpResponse<byte[]> range =
        HTTP.send(
            HttpRequest.newBuilder(url).header("Range", "bytes=0-99").GET().build(),
            HttpResponse.BodyHandlers.ofByteArray());
    assertThat(range.statusCode()).isEqualTo(206);
    assertThat(range.body()).isEqualTo(Arrays.copyOf(file, 100));
  }

  @Test
  void audioThatIsNotReadyIsNotPlayable() throws Exception {
    byte[] file = randomAudio();
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));

    playback(issued.get("audioAssetId").asString(), token)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_PLAYABLE"));
  }

  @Test
  void unknownAudioHasNoPlaybackUrl() throws Exception {
    playback(UUID.randomUUID().toString(), token)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CHARTING_AUDIO_NOT_FOUND"));
  }

  /** permit-all 체인도 역할 검사. 토큰 없음 401, 수간호사 403 */
  @Test
  void playbackNeedsANurse() throws Exception {
    String audioAssetId = uploadReady(randomAudio());

    mockMvc
        .perform(get("/api/audio-assets/" + audioAssetId + "/playback"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    playback(audioAssetId, tokenOf(STAFF_PREFIX + UUID.randomUUID(), "HEAD_NURSE"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
  }

  // --- 도움 메서드 ---

  private ResultActions playback(String audioAssetId, String bearer) throws Exception {
    return mockMvc.perform(
        get("/api/audio-assets/" + audioAssetId + "/playback")
            .header("Authorization", "Bearer " + bearer));
  }

  private ResultActions issue(ObjectNode body) throws Exception {
    return mockMvc.perform(
        post("/api/audio-assets")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body)));
  }

  private static JsonNode body(ResultActions result) throws Exception {
    return JSON.readTree(
        result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  private ResultActions complete(String audioAssetId, String checksum) throws Exception {
    ObjectNode body = JSON.createObjectNode().put("durationMs", DURATION_MS);
    if (checksum != null) {
      body.put("checksum", checksum);
    }
    return mockMvc.perform(
        post("/api/audio-assets/" + audioAssetId + "/complete")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body)));
  }

  private String uploadReady(byte[] file) throws Exception {
    JsonNode issued = body(issue(request(file)).andExpect(status().isOk()));
    assertThat(put(issued, file)).isEqualTo(200);
    String audioAssetId = issued.get("audioAssetId").asString();
    complete(audioAssetId, null).andExpect(status().isOk());
    return audioAssetId;
  }

  /** 앱과 같은 방식. uploadHeaders 만 붙이고 Content-Length 는 HTTP 클라이언트가 넣음 */
  private static int put(JsonNode issued, byte[] body) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(issued.get("uploadUrl").asString()))
            .PUT(HttpRequest.BodyPublishers.ofByteArray(body));
    issued
        .get("uploadHeaders")
        .properties()
        .forEach(header -> request.header(header.getKey(), header.getValue().asString()));
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
  }

  private static ObjectNode request(byte[] file) throws Exception {
    return JSON.createObjectNode()
        .put("clientUploadId", UUID.randomUUID().toString())
        .put("mimeType", MIME)
        .put("sizeBytes", (long) file.length)
        .put("checksum", sha256(file));
  }

  /** docs/api 공유 fixture 에 이 테스트의 음성 자산과 새 멱등키를 넣은 Capture 요청 */
  private static String captureBody(String audioAssetId) throws Exception {
    ObjectNode body =
        (ObjectNode)
            JSON.readTree(
                new ClassPathResource("fixtures/capture-create-request.json")
                    .getContentAsString(StandardCharsets.UTF_8));
    body.put("clientCaptureId", UUID.randomUUID().toString());
    body.putObject("audio").put("audioAssetId", audioAssetId);
    return JSON.writeValueAsString(body);
  }

  private static byte[] randomAudio() {
    byte[] bytes = new byte[4096];
    ThreadLocalRandom.current().nextBytes(bytes);
    return bytes;
  }

  private static String sha256(byte[] bytes) throws Exception {
    return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  private String tokenOf(String staff) {
    return tokenOf(staff, "NURSE");
  }

  private String tokenOf(String staff, String role) {
    return tokenService
        .issue(new NurseRef(staff, "테스트 간호사", role, "ward-3", Shift.DAY), Instant.now())
        .value();
  }

  private void ensureBucket() {
    try {
      s3Client.headBucket(b -> b.bucket(props.storage().bucket()));
    } catch (NoSuchBucketException e) {
      s3Client.createBucket(b -> b.bucket(props.storage().bucket()));
    }
  }

  private String statusOf(String audioAssetId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM audio_asset WHERE id = ?::uuid", String.class, audioAssetId);
  }

  private int assetCountOf(String staff) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audio_asset WHERE owner_staff_id = ?", Integer.class, staff);
  }

  private record Outcome<T>(T value, Throwable error) {}

  private static <T> List<Outcome<?>> runTogether(int callers, Callable<T> call) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (int i = 0; i < callers; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<Outcome<?>> outcomes = new ArrayList<>();
      for (Future<T> future : futures) {
        try {
          outcomes.add(new Outcome<>(future.get(), null));
        } catch (ExecutionException e) {
          outcomes.add(new Outcome<>(null, e.getCause()));
        }
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }
}
