package com.ssafy.nightingale.realtime;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/** 병동 단위 구독자 관리와 브로드캐스트. 서버 인스턴스가 하나라 구독자 목록은 JVM 메모리에 둔다. 인스턴스를 늘리면 그때 Redis pub/sub 을 붙인다. */
@Component
@Slf4j
@RequiredArgsConstructor
public class WardSocketHandler extends TextWebSocketHandler {

  /** 세션당 전송 대기 한도. 느린 클라이언트 하나가 전체를 막지 않게 한다. */
  private static final int SEND_TIME_LIMIT_MS = 2_000;

  private static final int SEND_BUFFER_SIZE_LIMIT = 256 * 1024;

  private final ObjectMapper objectMapper;

  /** wardId → (sessionId → session). */
  private final Map<String, Map<String, WebSocketSession>> sessionsByWard =
      new ConcurrentHashMap<>();

  private final Map<String, AtomicLong> seqByWard = new ConcurrentHashMap<>();

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    String wardId = wardIdOf(session);
    WebSocketSession safe =
        new ConcurrentWebSocketSessionDecorator(
            session, SEND_TIME_LIMIT_MS, SEND_BUFFER_SIZE_LIMIT);
    sessionsByWard
        .computeIfAbsent(wardId, k -> new ConcurrentHashMap<>())
        .put(session.getId(), safe);
    log.debug(
        "ws connected ward={} session={} subscribers={}",
        wardId,
        session.getId(),
        subscriberCount(wardId));
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    String wardId = wardIdOf(session);
    Map<String, WebSocketSession> sessions = sessionsByWard.get(wardId);
    if (sessions != null) {
      sessions.remove(session.getId());
    }
    log.debug("ws closed ward={} session={} status={}", wardId, session.getId(), status);
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    // 클라이언트 입력은 REST 로 받는다. 여기로 오는 메시지는 기록만 남긴다.
    log.debug("ws inbound ignored ward={} payload={}", wardIdOf(session), message.getPayload());
  }

  /** 병동 구독자 전원에게 봉투를 보낸다. seq 는 병동별로 1씩 올라간다. */
  public void broadcast(String wardId, String type, Object payload) {
    Map<String, WebSocketSession> sessions = sessionsByWard.getOrDefault(wardId, Map.of());
    if (sessions.isEmpty()) {
      return;
    }
    long seq = seqByWard.computeIfAbsent(wardId, k -> new AtomicLong()).incrementAndGet();
    TextMessage message =
        new TextMessage(
            objectMapper.writeValueAsString(new Envelope(type, seq, Instant.now(), payload)));
    for (WebSocketSession session : sessions.values()) {
      try {
        if (session.isOpen()) {
          session.sendMessage(message);
        }
      } catch (IOException e) {
        log.warn("ws send failed ward={} session={}: {}", wardId, session.getId(), e.getMessage());
      }
    }
  }

  public int subscriberCount(String wardId) {
    return sessionsByWard.getOrDefault(wardId, Map.of()).size();
  }

  static String wardIdOf(WebSocketSession session) {
    URI uri = session.getUri();
    if (uri == null || uri.getPath() == null) {
      return "unknown";
    }
    String path = uri.getPath();
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
