package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 메시지를 받지 않는(전송이 멈춘) 연결이 있어도 다른 구독자와 broadcast 를 부른 쪽이 기다리지 않는지 확인한다. 네트워크 없이 가짜 세션으로 확인하는 단위 테스트라
 * Docker 가 필요 없다.
 */
class WardSocketHandlerSlowClientTest {

  private static final String WARD_ID = "ward-slow";

  /** 다른 스레드의 전송·닫기를 기다리는 한도. 정상이면 바로 끝나고, CI 서버가 바쁠 때만 길어진다 */
  private static final Duration WAIT = Duration.ofSeconds(10);

  private final ObjectMapper objectMapper = JsonMapper.builder().build();
  private final WardSocketHandler handler = new WardSocketHandler(objectMapper);

  /** 멈춘 연결의 전송을 풀어 주는 스위치. 테스트가 끝나면 풀어서 전송 스레드를 끝낸다. */
  private final CountDownLatch unblock = new CountDownLatch(1);

  @AfterEach
  void release() {
    unblock.countDown();
  }

  @Test
  void stuckClientDoesNotDelayOtherSubscribersOrCaller() throws Exception {
    BlockingQueue<String> fastReceived = new LinkedBlockingQueue<>();
    handler.afterConnectionEstablished(stuckSession());
    handler.afterConnectionEstablished(fastSession(fastReceived));

    long started = System.nanoTime();
    for (int i = 0; i < 3; i++) {
      handler.broadcast(WARD_ID, "test.ping", List.of());
    }
    Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

    // 멈춘 연결은 테스트가 끝날 때까지 안 풀리므로, 전송을 기다렸다면 이 시간을 넘긴다.
    assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
    assertThat(seqs(fastReceived, 3)).containsExactly(1L, 2L, 3L);
  }

  @Test
  void clientThatFallsTooFarBehindIsClosedAndRemoved() throws Exception {
    int total = WardSocketHandler.MAX_PENDING_MESSAGES + 5;
    BlockingQueue<String> fastReceived = new LinkedBlockingQueue<>();
    WebSocketSession stuck = stuckSession();
    handler.afterConnectionEstablished(stuck);
    handler.afterConnectionEstablished(fastSession(fastReceived));

    // 정상 연결은 한 건씩 받고 다음을 보낸다. 몰아서 보내면 CI 서버가 바쁠 때 정상 연결의 전송 스레드가 늦게 돌아
    // 그 줄도 넘쳐 함께 끊긴다(S15P31C101-600). 이렇게 하면 멈춘 연결의 줄만 넘친다
    List<Long> fastSeqs = new ArrayList<>();
    for (int i = 0; i < total; i++) {
      handler.broadcast(WARD_ID, "test.ping", List.of());
      fastSeqs.addAll(seqs(fastReceived, 1));
    }

    verify(stuck, timeout(WAIT.toMillis())).close(CloseStatus.SESSION_NOT_RELIABLE);
    assertThat(handler.subscriberCount(WARD_ID)).isEqualTo(1);
    assertThat(fastSeqs).isEqualTo(LongStream.rangeClosed(1, total).boxed().toList());
  }

  /** sendMessage 가 {@link #unblock} 전까지 돌아오지 않는 연결. 화면이 꺼져 메시지를 안 읽는 폰 역할. */
  private WebSocketSession stuckSession() throws Exception {
    WebSocketSession session = session("stuck");
    doAnswer(
            invocation -> {
              unblock.await();
              return null;
            })
        .when(session)
        .sendMessage(any());
    return session;
  }

  /** 받은 메시지를 바로 기록하는 연결. 정상 동작하는 웹 대시보드 역할. */
  private WebSocketSession fastSession(BlockingQueue<String> received) throws Exception {
    WebSocketSession session = session("fast");
    doAnswer(
            invocation -> {
              received.add(invocation.<TextMessage>getArgument(0).getPayload());
              return null;
            })
        .when(session)
        .sendMessage(any());
    return session;
  }

  private static WebSocketSession session(String id) {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn(id);
    when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/wards/" + WARD_ID));
    when(session.isOpen()).thenReturn(true);
    return session;
  }

  private List<Long> seqs(BlockingQueue<String> received, int count) throws Exception {
    List<Long> seqs = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      String json = received.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
      assertThat(json).as("message %d of %d", i + 1, count).isNotNull();
      seqs.add(objectMapper.readTree(json).get("seq").asLong());
    }
    return seqs;
  }
}
