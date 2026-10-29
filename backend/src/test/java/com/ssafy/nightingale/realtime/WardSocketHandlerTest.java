package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.TestcontainersConfiguration;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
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

/** 실제 포트로 WebSocket 을 열어 병동 구독과 봉투 브로드캐스트를 확인한다. 핸들러는 테스트끼리 공유하므로 테스트마다 병동 ID 를 다르게 쓴다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WardSocketHandlerTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private WardSocketHandler handler;
  @Autowired private RealtimePublisher publisher;
  @Autowired private ObjectMapper objectMapper;

  @Test
  void broadcastsEnvelopeToWardSubscribers() throws Exception {
    String wardId = "ward-test-1";
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    WebSocketSession session = connect(wardId, received);
    try {
      waitUntilSubscribed(wardId, 1);

      publisher.broadcast(wardId, "test.ping", Map.of("hello", "world"));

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

  @Test
  void concurrentBroadcastsReachEverySubscriberInSameSeqOrder() throws Exception {
    String wardId = "ward-test-2";
    int threads = 4;
    int perThread = 50;
    int total = threads * perThread;
    BlockingQueue<String> web = new LinkedBlockingQueue<>();
    BlockingQueue<String> app = new LinkedBlockingQueue<>();
    WebSocketSession webSession = connect(wardId, web);
    WebSocketSession appSession = connect(wardId, app);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      waitUntilSubscribed(wardId, 2);

      List<Future<?>> jobs = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        jobs.add(
            pool.submit(
                () -> {
                  for (int i = 0; i < perThread; i++) {
                    publisher.broadcast(wardId, "test.ping", Map.of("i", i));
                  }
                }));
      }
      for (Future<?> job : jobs) {
        job.get(10, TimeUnit.SECONDS);
      }

      List<Long> expected = LongStream.rangeClosed(1, total).boxed().toList();
      assertThat(seqs(web, total)).isEqualTo(expected);
      assertThat(seqs(app, total)).isEqualTo(expected);
      assertThat(publisher.currentSeq(wardId)).isEqualTo(total);
    } finally {
      pool.shutdownNow();
      webSession.close();
      appSession.close();
    }
  }

  @Test
  void seqAdvancesWithoutSubscribers() {
    String wardId = "ward-test-3";
    assertThat(publisher.currentSeq(wardId)).isZero();

    publisher.broadcast(wardId, "test.ping", Map.of());
    publisher.broadcast(wardId, "test.ping", Map.of());

    assertThat(publisher.currentSeq(wardId)).isEqualTo(2);
  }

  private WebSocketSession connect(String wardId, BlockingQueue<String> received) throws Exception {
    return new StandardWebSocketClient()
        .execute(
            new TextWebSocketHandler() {
              @Override
              protected void handleTextMessage(WebSocketSession s, TextMessage message) {
                received.add(message.getPayload());
              }
            },
            "ws://localhost:" + port + "/ws/wards/" + wardId)
        .get(5, TimeUnit.SECONDS);
  }

  private List<Long> seqs(BlockingQueue<String> received, int count) throws Exception {
    List<Long> seqs = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      String json = received.poll(5, TimeUnit.SECONDS);
      assertThat(json).as("message %d of %d", i + 1, count).isNotNull();
      seqs.add(objectMapper.readValue(json, Envelope.class).seq());
    }
    return seqs;
  }

  private void waitUntilSubscribed(String wardId, int count) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (handler.subscriberCount(wardId) < count && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertThat(handler.subscriberCount(wardId)).isEqualTo(count);
  }
}
