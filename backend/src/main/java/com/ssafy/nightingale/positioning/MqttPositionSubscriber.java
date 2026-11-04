package com.ssafy.nightingale.positioning;

import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.MqttClientState;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient;
import com.hivemq.client.mqtt.mqtt3.Mqtt3ClientBuilder;
import com.hivemq.client.mqtt.mqtt3.message.publish.Mqtt3Publish;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 위치 팀 프로그램이 MQTT 로 보내는 계산된 위치를 구독해 {@link PositionIngestService} 에 넘긴다(POS-02). 토픽·브로커 주소는 {@code
 * nightingale.positioning.mqtt.*}.
 *
 * <p>메시지 하나는 위치 한 건({@code {...}})이거나 여러 건({@code [...]})이다. 모양이 틀린 메시지는 경고만 남기고 다음 메시지를 기다린다. 브로커가
 * 끊기면 클라이언트가 스스로 다시 붙고(1초부터 2분까지 늘려 가며 재시도), 붙을 때마다 다시 구독한다. 서버가 뜰 때 브로커가 없어도 기동은 막지 않는다.
 *
 * <p>메시지 처리(DB 조회·전송)는 수신 스레드 하나에서 순서대로 한다. 같은 태그의 순서가 지켜지고 브로커 I/O 스레드를 막지 않는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "nightingale.positioning.mqtt.enabled", havingValue = "true")
@RequiredArgsConstructor
public class MqttPositionSubscriber {

  private final NightingaleProperties props;
  private final PositionIngestService ingestService;
  private final ObjectMapper objectMapper;

  private Mqtt3AsyncClient client;
  private ExecutorService worker;
  private volatile boolean subscribed;
  private volatile boolean stopping;

  @PostConstruct
  void start() {
    NightingaleProperties.Mqtt mqtt = props.positioning().mqtt();
    URI uri = URI.create(mqtt.url());
    boolean ssl =
        "ssl".equalsIgnoreCase(uri.getScheme()) || "tls".equalsIgnoreCase(uri.getScheme());
    int port = uri.getPort() > 0 ? uri.getPort() : (ssl ? 8883 : 1883);

    worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("mqtt-positions").factory());

    Mqtt3ClientBuilder builder =
        MqttClient.builder()
            .useMqttVersion3()
            .identifier(mqtt.clientId() + "-" + randomSuffix())
            .serverHost(uri.getHost())
            .serverPort(port)
            .automaticReconnectWithDefaultConfig()
            .addConnectedListener(
                context -> {
                  log.info("MQTT connected {} → subscribe {}", mqtt.url(), mqtt.topic());
                  subscribe(mqtt.topic());
                })
            .addDisconnectedListener(
                context -> {
                  subscribed = false;
                  if (stopping) {
                    // disconnect() 만으로는 재접속 대기 중인 클라이언트가 멈추지 않는다. 서버를 내릴 때는 재시도를 끈다
                    context.getReconnector().reconnect(false);
                    return;
                  }
                  log.warn(
                      "MQTT disconnected {} ({}), reconnect={}",
                      mqtt.url(),
                      context.getCause().toString(),
                      context.getReconnector().isReconnect());
                });
    if (ssl) {
      builder = builder.sslWithDefaultConfig();
    }
    if (mqtt.username() != null && !mqtt.username().isBlank()) {
      builder =
          builder
              .simpleAuth()
              .username(mqtt.username())
              .password(
                  (mqtt.password() == null ? "" : mqtt.password()).getBytes(StandardCharsets.UTF_8))
              .applySimpleAuth();
    }
    client = builder.buildAsync();
    client
        .connectWith()
        .cleanSession(true)
        .keepAlive(30)
        .send()
        .whenComplete(
            (ack, error) -> {
              if (error != null) {
                log.warn(
                    "MQTT first connect to {} failed, will retry: {}",
                    mqtt.url(),
                    error.toString());
              }
            });
  }

  @PreDestroy
  void stop() {
    stopping = true;
    if (client != null) {
      try {
        client.disconnect().get(3, TimeUnit.SECONDS);
      } catch (Exception e) {
        log.debug("MQTT disconnect on shutdown: {}", e.toString());
      }
    }
    if (worker != null) {
      worker.shutdownNow();
    }
  }

  /** 브로커에 붙으려고 재시도 중인지(끊겨서 기다리는 중). 멈춘 뒤에는 false 여야 한다. 테스트용 */
  boolean isRetrying() {
    return client != null && client.getState() == MqttClientState.DISCONNECTED_RECONNECT;
  }

  /** 브로커에 붙어 토픽 구독까지 마쳤는지. 테스트가 기다릴 때 쓴다 */
  public boolean isSubscribed() {
    return subscribed;
  }

  private void subscribe(String topic) {
    client
        .subscribeWith()
        .topicFilter(topic)
        .qos(MqttQos.AT_LEAST_ONCE)
        .callback(this::onMessage)
        .executor(worker)
        .send()
        .whenComplete(
            (ack, error) -> {
              if (error != null) {
                log.error("MQTT subscribe {} failed", topic, error);
              } else {
                subscribed = true;
                log.info("MQTT subscribed {} ({})", topic, ack.getReturnCodes());
              }
            });
  }

  void onMessage(Mqtt3Publish publish) {
    Instant receivedAt = Instant.now();
    byte[] payload = publish.getPayloadAsBytes();
    try {
      List<PositionReport> reports = parse(payload);
      List<IngestOutcome> outcomes = ingestService.acceptAll(reports, receivedAt, false);
      if (log.isTraceEnabled()) {
        log.trace("MQTT positions {} → {}", reports.size(), outcomes);
      }
    } catch (JacksonException e) {
      log.warn(
          "MQTT position message ignored (JSON 아님): {} / {}",
          e.getOriginalMessage(),
          new String(payload, 0, Math.min(payload.length, 200), StandardCharsets.UTF_8));
    } catch (RuntimeException e) {
      log.error("MQTT position message failed", e);
    }
  }

  /**
   * JSON 객체면 한 건, 배열이면 요소마다 한 건. 요소 하나가 위치 모양으로 바뀌지 않아도(enum 값이 틀림, 숫자 자리에 문자 등) 나머지는 살리고 그 자리는
   * null 로 둔다. null 은 {@link PositionIngestService#accept} 가 {@link
   * IngestOutcome#DROPPED_MALFORMED} 로 처리한다.
   *
   * @throws JacksonException JSON 자체가 아닐 때
   */
  List<PositionReport> parse(byte[] payload) {
    JsonNode root = objectMapper.readTree(payload);
    if (!root.isArray()) {
      return Collections.singletonList(toReport(root, -1));
    }
    List<PositionReport> reports = new ArrayList<>(root.size());
    for (int i = 0; i < root.size(); i++) {
      reports.add(toReport(root.get(i), i));
    }
    return reports;
  }

  private PositionReport toReport(JsonNode node, int index) {
    try {
      return node.isObject() ? objectMapper.treeToValue(node, PositionReport.class) : null;
    } catch (JacksonException e) {
      log.warn(
          "MQTT position element {} ignored (모양이 맞지 않음): {}",
          index < 0 ? "" : "#" + index,
          e.getOriginalMessage());
      return null;
    }
  }

  /** 기동마다 다른 클라이언트 ID 접미어(6자리 16진수) */
  private static String randomSuffix() {
    return Integer.toHexString(ThreadLocalRandom.current().nextInt(0x100000, 0xFFFFFF));
  }
}
