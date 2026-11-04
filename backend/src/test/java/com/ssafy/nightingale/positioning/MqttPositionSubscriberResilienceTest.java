package com.ssafy.nightingale.positioning;

import static com.ssafy.nightingale.positioning.MqttPositionSubscriberTest.await;
import static com.ssafy.nightingale.positioning.MqttPositionSubscriberTest.report;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3BlockingClient;
import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.device.service.DeviceService;
import com.ssafy.nightingale.patient.service.PatientLinkService;
import com.ssafy.nightingale.positioning.PositionTestSupport.Recorder;
import com.ssafy.nightingale.ward.service.WardService;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.ObjectMapper;

/**
 * 브로커가 없거나 죽거나 인증을 요구할 때의 구독. 서버 기동 때 브로커가 없어도 기동은 막지 않고 브로커가 뜨면 붙는다. 브로커가 재시작되면 스스로 다시 붙어 다시 구독한다.
 * 아이디·비밀번호가 틀리면 붙지 못한 채 조용히 재시도만 하고, 맞으면 받는다. 테스트마다 브로커를 새로 띄우므로 느리다(수십 초). Docker 필요.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class MqttPositionSubscriberResilienceTest {

  @Autowired private DeviceService deviceService;
  @Autowired private WardService wardService;
  @Autowired private PatientLinkService patientLinkService;
  @Autowired private ObjectMapper objectMapper;

  private final Recorder recorder = new Recorder();
  private final String topic = "test/positions/" + UUID.randomUUID();
  private GenericContainer<?> broker;
  private MqttPositionSubscriber subscriber;
  private Mqtt3BlockingClient publisher;

  @AfterEach
  void tearDown() {
    if (publisher != null && publisher.getState().isConnected()) {
      publisher.disconnect();
    }
    if (subscriber != null) {
      subscriber.stop();
    }
    if (broker != null) {
      broker.stop();
    }
  }

  @Test
  void brokerDownAtStartupDoesNotBlockAndIsPickedUpWhenItComesUp() throws Exception {
    int port = freePort();
    subscriber = subscriber("tcp://localhost:" + port, null, null);

    assertThatCode(subscriber::start).as("브로커 없이도 기동은 된다").doesNotThrowAnyException();
    Thread.sleep(1_500);
    assertThat(subscriber.isSubscribed()).isFalse();

    broker = anonymousBrokerOnFixedPort(port);
    broker.start();

    await("브로커가 뜬 뒤 구독", subscriber::isSubscribed, 60);
    connectPublisher(port, null, null);
    publish(report("patient-tag-01", 1.0, 1730000000123L));
    await("position.updated", () -> !recorder.sent.isEmpty());
  }

  @Test
  void brokerRestartTriggersReconnectAndResubscribe() throws Exception {
    // 호스트 포트를 고정해야 docker restart 뒤에도 같은 주소다(임의 포트는 재시작 때 새로 배정된다)
    int port = freePort();
    broker = anonymousBrokerOnFixedPort(port);
    broker.start();
    subscriber = subscriber("tcp://localhost:" + port, null, null);
    subscriber.start();
    await("구독", subscriber::isSubscribed);

    broker.getDockerClient().restartContainerCmd(broker.getContainerId()).exec();
    await("끊김 감지", () -> !subscriber.isSubscribed(), 30);
    await("다시 구독", subscriber::isSubscribed, 60);

    connectPublisher(port, null, null);
    publish(report("patient-tag-02", 7.0, 1730000000123L));
    await("재시작 뒤 수신", () -> !recorder.sent.isEmpty());
    assertThat(recorder.positionsFor("patient-tag-02").getFirst().x()).isEqualTo(7.0);
  }

  @Test
  void stopWhileTheBrokerIsDownEndsTheRetries() throws Exception {
    int port = freePort();
    subscriber = subscriber("tcp://localhost:" + port, null, null);
    subscriber.start();
    await("재시도 상태", subscriber::isRetrying, 15);

    subscriber.stop();
    await("재시도 종료", () -> !subscriber.isRetrying(), 15);
    Thread.sleep(2_500); // 재접속 간격(1초~)이 지나도 다시 시도하지 않는다
    assertThat(subscriber.isRetrying()).isFalse();
    assertThat(subscriber.isSubscribed()).isFalse();
    subscriber = null;
  }

  @Test
  void wrongCredentialsNeverSubscribeAndRightOnesDo() throws Exception {
    broker =
        new GenericContainer<>("eclipse-mosquitto:2")
            .withExposedPorts(1883)
            .withCopyFileToContainer(
                MountableFile.forClasspathResource("mosquitto/mosquitto-auth.conf"),
                "/mosquitto/config/mosquitto.conf")
            .withCopyFileToContainer(
                MountableFile.forClasspathResource("mosquitto/passwd"), "/mosquitto/config/passwd")
            .waitingFor(Wait.forListeningPort());
    broker.start();
    String url = "tcp://" + broker.getHost() + ":" + broker.getMappedPort(1883);

    MqttPositionSubscriber wrong = subscriber(url, "nightingale", "wrong-pw");
    assertThatCode(wrong::start).doesNotThrowAnyException();
    Thread.sleep(3_000);
    assertThat(wrong.isSubscribed()).as("틀린 비밀번호로는 구독되지 않는다").isFalse();
    assertThat(wrong.isRetrying()).as("틀려도 포기하지 않고 재시도한다(비밀번호를 고치면 붙는다)").isTrue();
    wrong.stop();
    await("멈춘 뒤 재시도 종료", () -> !wrong.isRetrying(), 15);

    MqttPositionSubscriber anonymous = subscriber(url, null, null);
    anonymous.start();
    Thread.sleep(3_000);
    assertThat(anonymous.isSubscribed()).as("인증을 요구하는 브로커에 익명으로는 안 된다").isFalse();
    anonymous.stop();

    subscriber = subscriber(url, "nightingale", "secret-pw");
    subscriber.start();
    await("맞는 비밀번호로 구독", subscriber::isSubscribed);
    connectPublisher(broker.getMappedPort(1883), "nightingale", "secret-pw");
    publish(report("patient-tag-03", 2.0, 1730000000123L));
    await("position.updated", () -> !recorder.sent.isEmpty());
    assertThat(recorder.positionsFor("patient-tag-03").getFirst().x()).isEqualTo(2.0);
  }

  private MqttPositionSubscriber subscriber(String url, String username, String password) {
    NightingaleProperties.Mqtt mqtt =
        new NightingaleProperties.Mqtt(
            true, url, topic, "test-backend-" + UUID.randomUUID(), username, password);
    NightingaleProperties props = PositionTestSupport.props(mqtt);
    PositionIngestService ingest =
        new PositionIngestService(
            deviceService, wardService, patientLinkService, new LivePositions(), recorder, props);
    return new MqttPositionSubscriber(props, ingest, objectMapper);
  }

  @SuppressWarnings({"deprecation", "resource"})
  private static GenericContainer<?> anonymousBrokerOnFixedPort(int port) {
    return new FixedHostPortGenericContainer<>("eclipse-mosquitto:2")
        .withFixedExposedPort(port, 1883)
        .withCopyFileToContainer(
            MountableFile.forClasspathResource("mosquitto/mosquitto.conf"),
            "/mosquitto/config/mosquitto.conf")
        .waitingFor(Wait.forListeningPort());
  }

  private void connectPublisher(int port, String username, String password) {
    var builder =
        MqttClient.builder()
            .useMqttVersion3()
            .identifier("test-positioning-team-" + UUID.randomUUID())
            .serverHost("localhost")
            .serverPort(port);
    if (username != null) {
      builder =
          builder
              .simpleAuth()
              .username(username)
              .password(password.getBytes(StandardCharsets.UTF_8))
              .applySimpleAuth();
    }
    publisher = builder.buildBlocking();
    publisher.connect();
  }

  private void publish(String json) {
    publisher
        .publishWith()
        .topic(topic)
        .qos(MqttQos.AT_LEAST_ONCE)
        .payload(json.getBytes(StandardCharsets.UTF_8))
        .send();
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }
}
