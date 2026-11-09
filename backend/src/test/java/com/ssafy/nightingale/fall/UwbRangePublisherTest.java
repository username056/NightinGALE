package com.ssafy.nightingale.fall;

import static com.ssafy.nightingale.fall.SensorBatchJson.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.fall.service.UwbRangePublisher;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 받은 UWB 측거를 위치 서버용 MQTT {@code nightingale/ranges} 로 넘긴다(S15P31C101-631). 디버그 설정(uwb-debug)이 꺼져
 * 있어도 넘기고, 태그를 몰라도 넘긴다. FD-01 의 {@code uwb} 는 게이트웨이 ID 가 앵커가 된다. Docker 필요(PostgreSQL + Mosquitto).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "nightingale.fall.uwb-debug=false")
@ActiveProfiles("test")
class UwbRangePublisherTest {

  private static final String GATEWAY_KEY = "test-gateway-service-key";
  private static final String TOPIC = "test/ranges/" + UUID.randomUUID();

  private static final GenericContainer<?> MOSQUITTO =
      new GenericContainer<>("eclipse-mosquitto:2")
          .withExposedPorts(1883)
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("mosquitto/mosquitto.conf"),
              "/mosquitto/config/mosquitto.conf")
          .waitingFor(Wait.forListeningPort());

  static {
    MOSQUITTO.start();
  }

  @DynamicPropertySource
  static void mqtt(DynamicPropertyRegistry registry) {
    registry.add("nightingale.fall.ranges-mqtt.enabled", () -> "true");
    registry.add(
        "nightingale.fall.ranges-mqtt.url",
        () -> "tcp://" + MOSQUITTO.getHost() + ":" + MOSQUITTO.getMappedPort(1883));
    registry.add("nightingale.fall.ranges-mqtt.topic", () -> TOPIC);
    registry.add("nightingale.fall.ranges-mqtt.username", () -> "");
  }

  @AfterAll
  static void stopBroker() {
    MOSQUITTO.stop();
  }

  @Autowired private WebApplicationContext context;
  @Autowired private UwbRangePublisher publisher;
  @Autowired private ObjectMapper objectMapper;

  private static final BlockingQueue<String> received = new LinkedBlockingQueue<>();
  private static Mqtt3AsyncClient subscriber;

  @BeforeAll
  static void subscribe() throws Exception {
    subscriber =
        MqttClient.builder()
            .useMqttVersion3()
            .identifier("test-positioning-" + UUID.randomUUID())
            .serverHost(MOSQUITTO.getHost())
            .serverPort(MOSQUITTO.getMappedPort(1883))
            .buildAsync();
    subscriber.connect().get(5, TimeUnit.SECONDS);
    subscriber
        .subscribeWith()
        .topicFilter(TOPIC)
        .qos(MqttQos.AT_MOST_ONCE)
        .callback(p -> received.add(new String(p.getPayloadAsBytes())))
        .send()
        .get(5, TimeUnit.SECONDS);
  }

  @BeforeEach
  void waitConnected() throws Exception {
    long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (!publisher.isConnected() && System.nanoTime() < until) {
      Thread.sleep(50);
    }
    assertThat(publisher.isConnected()).isTrue();
    received.clear();
  }

  @Test
  void anchorRangesArePublishedPerAnchorAndTagEvenForUnknownTag() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String body =
        """
        {"gatewayId": "c33-anchor-b", "ranges": [
          {"anchorId": "B", "tagId": "patient-tag-01", "ms": 1000, "status": 0, "distanceCm": 310},
          {"anchorId": "C", "tagId": "patient-tag-01", "ms": 900, "status": 0, "distanceCm": 198},
          {"anchorId": "B", "tagId": "patient-tag-01", "ms": 1200, "status": 2, "distanceCm": 65535},
          {"anchorId": "B", "tagId": "no-such-tag", "ms": 1200, "status": 0, "distanceCm": 1}]}
        """;
    mockMvc
        .perform(
            post("/api/internal/uwb-ranges")
                .header("X-Service-Key", GATEWAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accepted").value(4));

    List<JsonNode> msgs = take(3);
    JsonNode b = msgs.get(0);
    assertThat(b.get("anchor_id").asString()).isEqualTo("B");
    assertThat(b.get("tag_id").asString()).isEqualTo("patient-tag-01");
    assertThat(b.get("gateway_id").asString()).isEqualTo("c33-anchor-b");
    assertThat(b.get("received_at_ms").asLong()).isPositive();
    assertThat(b.get("ranges")).hasSize(2);
    assertThat(b.get("ranges").get(0).get("distance_cm").asInt()).isEqualTo(310);
    assertThat(b.get("ranges").get(1).get("status").asInt()).isEqualTo(2);
    assertThat(msgs.get(1).get("anchor_id").asString()).isEqualTo("C");
    assertThat(msgs.get(2).get("tag_id").asString()).isEqualTo("no-such-tag");
  }

  @Test
  void fd01UwbFieldIsPublishedWithGatewayAsAnchor() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String body =
        batch("patient-tag-01", UUID.randomUUID().toString(), 1, 10)
            .replace(
                "\"battery\": 87,",
                "\"battery\": 87, \"uwb\": [{\"ms\": 1000, \"status\": 0, \"distanceCm\": 88}],");
    mockMvc
        .perform(
            post("/api/internal/sensor-batches")
                .header("X-Service-Key", GATEWAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());

    JsonNode m = take(1).getFirst();
    assertThat(m.get("anchor_id").asString()).isEqualTo("c33-01");
    assertThat(m.get("gateway_id").asString()).isEqualTo("c33-01");
    assertThat(m.get("ranges").get(0).get("distance_cm").asInt()).isEqualTo(88);
  }

  private List<JsonNode> take(int n) throws Exception {
    List<JsonNode> out = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      String s = received.poll(5, TimeUnit.SECONDS);
      assertThat(s).as("message %d", i + 1).isNotNull();
      out.add(objectMapper.readTree(s));
    }
    return out;
  }
}
