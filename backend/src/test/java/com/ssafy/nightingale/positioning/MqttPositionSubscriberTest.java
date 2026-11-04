package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThat;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3BlockingClient;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.ward.service.WardService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.ObjectMapper;

/**
 * 위치 팀처럼 Mosquitto 에 위치를 발행하면 백엔드가 구독해 {@code position.updated} 를 보낸다. 한 건과 배열 둘 다 받고, JSON 이 아니거나
 * 처리 중 오류가 난 메시지는 건너뛰고 다음 메시지를 계속 받는다. 시드 태그 {@code patient-tag-01~03}(ward-3)을 쓴다. 브로커 장애·인증은
 * {@link MqttPositionSubscriberResilienceTest}. Docker 필요(PostgreSQL + Mosquitto).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class MqttPositionSubscriberTest {

  private static final GenericContainer<?> MOSQUITTO =
      new GenericContainer<>("eclipse-mosquitto:2")
          .withExposedPorts(1883)
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("mosquitto/mosquitto.conf"),
              "/mosquitto/config/mosquitto.conf")
          .waitingFor(Wait.forListeningPort());

  @Autowired private DeviceService deviceService;
  @Autowired private WardService wardService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private ObjectMapper objectMapper;

  private final Recorder recorder = new Recorder();
  private final LivePositions livePositions = new LivePositions();
  private final String topic = "test/positions/" + UUID.randomUUID();
  private final AtomicBoolean failNextBatch = new AtomicBoolean(false);
  private MqttPositionSubscriber subscriber;
  private Mqtt3BlockingClient publisher;

  @BeforeAll
  static void startBroker() {
    MOSQUITTO.start();
  }

  @AfterAll
  static void stopBroker() {
    MOSQUITTO.stop();
  }

  @BeforeEach
  void setUp() {
    NightingaleProperties.Mqtt mqtt =
        new NightingaleProperties.Mqtt(
            true,
            "tcp://" + MOSQUITTO.getHost() + ":" + MOSQUITTO.getMappedPort(1883),
            topic,
            "test-backend-" + UUID.randomUUID(),
            null,
            null);
    NightingaleProperties props = PositionTestSupport.props(mqtt);
    // 한 번은 처리 중 예외를 던지게 할 수 있는 수신 서비스. 구독이 살아남는지 본다
    PositionIngestService ingest =
        new PositionIngestService(
            deviceService, wardService, patientLinkService, livePositions, recorder, props) {
          @Override
          public List<IngestOutcome> acceptAll(
              List<PositionReport> reports, Instant receivedAt, boolean replay) {
            if (failNextBatch.getAndSet(false)) {
              throw new IllegalStateException("boom");
            }
            return super.acceptAll(reports, receivedAt, replay);
          }
        };
    subscriber = new MqttPositionSubscriber(props, ingest, objectMapper);
    subscriber.start();
    await("구독", subscriber::isSubscribed);

    publisher =
        MqttClient.builder()
            .useMqttVersion3()
            .identifier("test-positioning-team-" + UUID.randomUUID())
            .serverHost(MOSQUITTO.getHost())
            .serverPort(MOSQUITTO.getMappedPort(1883))
            .buildBlocking();
    publisher.connect();
  }

  @AfterEach
  void tearDown() {
    if (publisher != null) {
      publisher.disconnect();
    }
    if (subscriber != null) {
      subscriber.stop();
    }
  }

  @Test
  void aSingleReportIsForwardedToTheTagsWard() {
    publish(
        """
        {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 3.12, "y_m": 1.80,
         "zone_id": "corridor", "measured_at_ms": 1730000000123, "age_ms": 150, "state": "valid",
         "anchor_ids": ["A","B","C"], "max_measurement_skew_ms": 40, "method": "least_squares_2d",
         "residual_m": 0.08, "config_version": "sim-layout-01"}
        """);

    await("position.updated", () -> !recorder.sent.isEmpty());
    assertThat(recorder.sent)
        .singleElement()
        .satisfies(s -> assertThat(s.wardId()).isEqualTo("ward-3"));
    PositionUpdated sent = recorder.positionsFor("patient-tag-01").getFirst();
    assertThat(sent.x()).isEqualTo(3.12);
    assertThat(sent.zoneId()).isEqualTo("corridor");
    assertThat(sent.state()).isEqualTo(PositionState.VALID);
    assertThat(sent.replay()).as("MQTT 로 온 위치는 재생이 아니다").isFalse();
  }

  @Test
  void anArrayIsForwardedAsSeveralReportsAndGarbageIsSkipped() {
    publish("this is not json");
    publish("");
    publish("   ");
    publish("[1, 2, 3]");
    publish("{\"target_id\": {\"nested\": true}}");
    publish(
        """
        [{"target_id": "patient-tag-02", "target_kind": "patient_tag", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         {"target_id": "patient-tag-03", "target_kind": "patient_tag", "x_m": null, "y_m": null,
          "zone_id": null, "state": "unknown", "measured_at_ms": 1730000000123}]
        """);

    await("position.updated 2건", () -> recorder.sent.size() >= 2);
    assertThat(recorder.sent)
        .extracting(s -> ((PositionUpdated) s.payload()).targetId())
        .containsExactly("patient-tag-02", "patient-tag-03");
    assertThat(recorder.positionsFor("patient-tag-03").getFirst().state())
        .isEqualTo(PositionState.UNKNOWN);
  }

  @Test
  void aBatchWithBadEntriesStillDeliversTheGoodOnes() {
    publish(
        """
        [{"target_id": "no-such-tag", "target_kind": "patient_tag", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         {"target_id": "nurse1", "target_kind": "nurse_phone", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000124}]
        """);

    await("position.updated", () -> !recorder.sent.isEmpty());
    assertThat(recorder.sent)
        .singleElement()
        .satisfies(
            s -> {
              PositionUpdated p = (PositionUpdated) s.payload();
              assertThat(p.targetId()).isEqualTo("patient-tag-01");
              assertThat(p.measuredAt()).isEqualTo(Instant.ofEpochMilli(1730000000124L));
            });
  }

  @Test
  void anElementThatCannotBeDeserializedDoesNotDropTheRestOfTheArray() {
    publish(
        """
        [{"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "VALID_ISH", "measured_at_ms": 1730000000123},
         {"target_id": "patient-tag-02", "target_kind": "robot", "x_m": 1.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         {"target_id": "patient-tag-03", "target_kind": "patient_tag", "x_m": "three", "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000123},
         42,
         {"target_id": "patient-tag-02", "target_kind": "patient_tag", "x_m": 5.0, "y_m": 2.0,
          "zone_id": "corridor", "state": "valid", "measured_at_ms": 1730000000124}]
        """);
    publish(
        """
        {"target_id": "patient-tag-01", "target_kind": "patient_tag", "x_m": 1.0, "y_m": 2.0,
         "zone_id": "corridor", "state": "nope", "measured_at_ms": 1730000000125}
        """);
    publish(report("patient-tag-01", 6.0, 1730000000126L));

    await("두 건", () -> recorder.sent.size() >= 2);
    assertThat(recorder.sent)
        .extracting(
            s ->
                ((PositionUpdated) s.payload()).targetId()
                    + "="
                    + ((PositionUpdated) s.payload()).x())
        .containsExactly("patient-tag-02=5.0", "patient-tag-01=6.0");
  }

  @Test
  void aProcessingErrorDoesNotKillTheSubscription() {
    failNextBatch.set(true);
    publish(report("patient-tag-01", 1.0, 1730000000123L));
    publish(report("patient-tag-01", 2.0, 1730000000124L));

    await("두 번째 메시지", () -> !recorder.sent.isEmpty());
    assertThat(recorder.positionsFor("patient-tag-01"))
        .singleElement()
        .satisfies(p -> assertThat(p.x()).isEqualTo(2.0));
    assertThat(subscriber.isSubscribed()).isTrue();
  }

  @Test
  void aLargeBatchIsProcessedInOrderAndRateLimited() {
    StringBuilder batch = new StringBuilder("[");
    int n = 200;
    for (int i = 0; i < n; i++) {
      if (i > 0) {
        batch.append(',');
      }
      batch.append(report("patient-tag-02", i, 1730000000000L + i));
    }
    batch.append(']');
    publish(batch.toString());

    await(
        "마지막 위치",
        () -> livePositions.lastOf("patient-tag-02").map(p -> p.x() == n - 1).orElse(false));
    assertThat(livePositions.lastOf("patient-tag-02"))
        .map(PositionUpdated::measuredAt)
        .contains(Instant.ofEpochMilli(1730000000000L + n - 1));
    List<PositionUpdated> sent = recorder.positionsFor("patient-tag-02");
    assertThat(sent).as("같은 수신 시각이라 첫 건만 보내고 나머지는 메모리만").hasSize(1);
    assertThat(sent.getFirst().x()).isEqualTo(0.0);
  }

  @Test
  void messagesOnOtherTopicsAndQos0AreHandledAsExpected() {
    publisher
        .publishWith()
        .topic(topic + "/other")
        .qos(MqttQos.AT_MOST_ONCE)
        .payload(report("patient-tag-01", 9.0, 1730000000123L).getBytes(StandardCharsets.UTF_8))
        .send();
    publisher
        .publishWith()
        .topic(topic)
        .qos(MqttQos.AT_MOST_ONCE)
        .payload(report("patient-tag-01", 1.0, 1730000000123L).getBytes(StandardCharsets.UTF_8))
        .send();

    await("QoS 0 메시지", () -> !recorder.sent.isEmpty());
    assertThat(recorder.positionsFor("patient-tag-01"))
        .as("다른 토픽(하위 토픽 포함)은 받지 않는다")
        .singleElement()
        .satisfies(p -> assertThat(p.x()).isEqualTo(1.0));
  }

  @Test
  void afterStopNothingMoreIsReceived() throws Exception {
    subscriber.stop();
    await("구독 해제", () -> !subscriber.isSubscribed());

    publish(report("patient-tag-01", 1.0, 1730000000123L));
    Thread.sleep(1_000);

    assertThat(recorder.sent).isEmpty();
    subscriber = null; // tearDown 에서 다시 stop 하지 않게
  }

  static String report(String tag, double x, long measuredAtMs) {
    return """
        {"target_id": "%s", "target_kind": "patient_tag", "x_m": %s, "y_m": 1.0,
         "zone_id": "corridor", "state": "valid", "measured_at_ms": %d}
        """
        .formatted(tag, x, measuredAtMs);
  }

  private void publish(String json) {
    publisher
        .publishWith()
        .topic(topic)
        .qos(MqttQos.AT_LEAST_ONCE)
        .payload(json.getBytes(StandardCharsets.UTF_8))
        .send();
  }

  static void await(String what, BooleanSupplier condition) {
    await(what, condition, 10);
  }

  static void await(String what, BooleanSupplier condition, int seconds) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError(what + " 을 " + seconds + "초 안에 받지 못했다");
      }
      try {
        Thread.sleep(20);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError("interrupted", e);
      }
    }
  }
}
