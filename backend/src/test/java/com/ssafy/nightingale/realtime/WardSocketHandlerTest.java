package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/** 실제 포트로 WebSocket 을 열어 병동 구독과 봉투 브로드캐스트를 확인한다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WardSocketHandlerTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private WardSocketHandler handler;
  @Autowired private ObjectMapper objectMapper;

  @Test
  void broadcastsEnvelopeToWardSubscribers() throws Exception {
    String wardId = "ward-test-1";
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    WebSocketSession session =
        new StandardWebSocketClient()
            .execute(
                new TextWebSocketHandler() {
                  @Override
                  protected void handleTextMessage(WebSocketSession s, TextMessage message) {
                    received.add(message.getPayload());
                  }
                },
                "ws://localhost:" + port + "/ws/wards/" + wardId)
            .get(5, TimeUnit.SECONDS);
    try {
      waitUntilSubscribed(wardId);

      handler.broadcast(wardId, "test.ping", Map.of("hello", "world"));

      String json = received.poll(5, TimeUnit.SECONDS);
      assertThat(json).isNotNull();
      Envelope envelope = objectMapper.readValue(json, Envelope.class);
      assertThat(envelope.type()).isEqualTo("test.ping");
      assertThat(envelope.seq()).isEqualTo(1L);
      assertThat(envelope.ts()).isNotNull();
      assertThat(envelope.payload()).isEqualTo(Map.of("hello", "world"));
    } finally {
      session.close();
    }
  }

  private void waitUntilSubscribed(String wardId) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (handler.subscriberCount(wardId) == 0 && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertThat(handler.subscriberCount(wardId)).isEqualTo(1);
  }
}
