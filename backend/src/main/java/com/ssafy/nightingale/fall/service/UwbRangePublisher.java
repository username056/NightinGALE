package com.ssafy.nightingale.fall.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hivemq.client.mqtt.MqttClient;
import com.hivemq.client.mqtt.MqttClientState;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient;
import com.hivemq.client.mqtt.mqtt3.Mqtt3ClientBuilder;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.UwbRange;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * 받은 UWB 측거를 위치 서버로 넘긴다: MQTT {@code nightingale/ranges}(설계 docs/위치추정/서버_위치계산_설계.md 2.1). 위치 서버가
 * 거리로 위치를 계산해 {@code nightingale/positions} 로 돌려주면 {@code positioning} 모듈이 받아 {@code
 * position.updated} 로 보낸다.
 *
 * <p>요청 하나(앵커 하나·태그 하나)를 메시지 하나로 QoS 0 으로 보낸다. 잃어도 0.5초 뒤 다음 묶음이 오므로 다시 보내지 않는다. 브로커가 끊겨 있으면 버리고(첫
 * 번째만 경고), 클라이언트가 스스로 다시 붙는다. 수신 요청 처리를 막거나 실패시키지 않는다. 서버가 뜰 때 브로커가 없어도 기동은 막지 않는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "nightingale.fall.ranges-mqtt.enabled", havingValue = "true")
@RequiredArgsConstructor
public class UwbRangePublisher {

  private final NightingaleProperties props;
  private final ObjectMapper objectMapper;

  private Mqtt3AsyncClient client;
  private volatile boolean stopping;

  /** 끊긴 동안 버린 것을 한 번만 경고한다. 다시 붙으면 초기화 */
  private final AtomicBoolean droppedWarned = new AtomicBoolean(false);

  @PostConstruct
  void start() {
    NightingaleProperties.Mqtt mqtt = props.fall().rangesMqtt();
    URI uri = URI.create(mqtt.url());
    boolean ssl =
        "ssl".equalsIgnoreCase(uri.getScheme()) || "tls".equalsIgnoreCase(uri.getScheme());
    int port = uri.getPort() > 0 ? uri.getPort() : (ssl ? 8883 : 1883);
    Mqtt3ClientBuilder builder =
        MqttClient.builder()
            .useMqttVersion3()
            .identifier(mqtt.clientId() + "-" + randomSuffix())
            .serverHost(uri.getHost())
            .serverPort(port)
            .automaticReconnectWithDefaultConfig()
            .addConnectedListener(
                context -> {
                  droppedWarned.set(false);
                  log.info(
                      "MQTT connected {} → publish UWB ranges to {}", mqtt.url(), mqtt.topic());
                })
            .addDisconnectedListener(
                context -> {
                  if (stopping) {
                    context.getReconnector().reconnect(false);
                    return;
                  }
                  log.warn(
                      "MQTT ranges publisher disconnected {} ({})",
                      mqtt.url(),
                      context.getCause().toString());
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
                    "MQTT ranges publisher first connect to {} failed, will retry: {}",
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
        log.debug("MQTT ranges publisher disconnect on shutdown: {}", e.toString());
      }
    }
  }

  /** 브로커에 붙어 있는지. 테스트가 기다릴 때 쓴다 */
  public boolean isConnected() {
    return client != null && client.getState() == MqttClientState.CONNECTED;
  }

  /**
   * 측거 묶음 하나를 보낸다. 끊겨 있거나 실패해도 예외를 던지지 않는다.
   *
   * @param anchorId 거리를 잰 앵커. FD-01 로 온 것은 게이트웨이 ID
   * @param gatewayId 서버로 보낸 게이트웨이(중계면 앵커와 다르다)
   */
  public void publish(
      String anchorId, String tagId, String gatewayId, Instant receivedAt, List<UwbRange> ranges) {
    if (ranges == null || ranges.isEmpty()) {
      return;
    }
    if (!isConnected()) {
      if (droppedWarned.compareAndSet(false, true)) {
        log.warn("MQTT ranges publisher not connected, dropping UWB ranges until it reconnects");
      }
      return;
    }
    byte[] payload;
    try {
      payload =
          objectMapper.writeValueAsBytes(
              new RangesMessage(
                  anchorId,
                  tagId,
                  gatewayId,
                  receivedAt.toEpochMilli(),
                  ranges.stream()
                      .map(r -> new RangeItem(r.ms(), r.status(), r.distanceCm()))
                      .toList()));
    } catch (JacksonException e) {
      log.warn("UWB ranges message encode failed tag={} anchor={}", tagId, anchorId, e);
      return;
    }
    client
        .publishWith()
        .topic(props.fall().rangesMqtt().topic())
        .qos(MqttQos.AT_MOST_ONCE)
        .payload(payload)
        .send()
        .whenComplete(
            (ack, error) -> {
              if (error != null) {
                log.debug("UWB ranges publish failed: {}", error.toString());
              }
            });
  }

  private static String randomSuffix() {
    byte[] bytes = new byte[4];
    new SecureRandom().nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  /** {@code nightingale/ranges} 메시지. 필드 이름은 위치 출력(6.2)과 같은 snake_case */
  record RangesMessage(
      @JsonProperty("anchor_id") String anchorId,
      @JsonProperty("tag_id") String tagId,
      @JsonProperty("gateway_id") String gatewayId,
      @JsonProperty("received_at_ms") long receivedAtMs,
      List<RangeItem> ranges) {}

  /** 앵커가 보낸 측거 그대로. 상태 0 이 성공, 실패면 거리 65535 */
  record RangeItem(long ms, int status, @JsonProperty("distance_cm") int distanceCm) {}
}
