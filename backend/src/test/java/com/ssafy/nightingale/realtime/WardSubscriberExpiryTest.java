package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

/** 토큰은 연결할 때만 확인하므로, 만료 시각이 되면 서버가 연결을 끊는지 확인한다. 가짜 세션을 쓰는 단위 테스트라 Docker 가 필요 없다. */
class WardSubscriberExpiryTest {

  private static final String WARD_ID = "ward-expiry";

  private final WardSocketHandler handler = new WardSocketHandler(JsonMapper.builder().build());

  @Test
  void connectionIsClosedWhenTokenExpires() throws Exception {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    WebSocketSession session = session("s1", Instant.now().plusMillis(500), received);
    handler.afterConnectionEstablished(session);

    handler.broadcast(WARD_ID, "test.ping", List.of());
    assertThat(received.poll(2, TimeUnit.SECONDS)).as("만료 전에는 받는다").isNotNull();

    verify(session, timeout(3_000)).close(WardSubscriber.TOKEN_EXPIRED);
  }

  @Test
  void connectionWithoutTokenIsNotClosed() throws Exception {
    WebSocketSession session = session("s2", null, new LinkedBlockingQueue<>());
    handler.afterConnectionEstablished(session);

    verify(session, after(1_000).never()).close(any(CloseStatus.class));
  }

  private static WebSocketSession session(
      String id, Instant expiresAt, BlockingQueue<String> received) throws Exception {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = new HashMap<>();
    if (expiresAt != null) {
      attributes.put(WardHandshakeInterceptor.EXPIRES_AT_ATTRIBUTE, expiresAt);
    }
    when(session.getId()).thenReturn(id);
    when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/wards/" + WARD_ID));
    when(session.getAttributes()).thenReturn(attributes);
    when(session.isOpen()).thenReturn(true);
    doAnswer(
            invocation -> {
              received.add(invocation.<TextMessage>getArgument(0).getPayload());
              return null;
            })
        .when(session)
        .sendMessage(any());
    return session;
  }
}
