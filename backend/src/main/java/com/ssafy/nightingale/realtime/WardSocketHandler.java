package com.ssafy.nightingale.realtime;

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
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/**
 * 병동 단위 구독자 관리와 브로드캐스트. 서버 인스턴스가 하나라 구독자 목록은 JVM 메모리에 둔다. 인스턴스를 늘리면 그때 Redis pub/sub 을 붙인다.
 *
 * <p>seq 는 서버가 재시작하면 0부터 다시 센다. 재시작하면 연결도 끊기므로 클라이언트는 재연결 후 스냅샷으로 다시 맞춘다.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class WardSocketHandler extends TextWebSocketHandler implements RealtimePublisher {

  /**
   * 연결 하나에 쌓아 둘 수 있는 보낼 메시지 수. 넘으면 클라이언트가 못 따라오는 것으로 보고 연결을 끊는다(재연결 후 스냅샷으로 복구). 환자 10명 위치가 초당 2번이면
   * 10초 남짓 분량이다.
   */
  static final int MAX_PENDING_MESSAGES = 256;

  private final ObjectMapper objectMapper;

  /** wardId → (sessionId → subscriber). */
  private final Map<String, Map<String, WardSubscriber>> subscribersByWard =
      new ConcurrentHashMap<>();

  private final Map<String, AtomicLong> seqByWard = new ConcurrentHashMap<>();

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    String wardId = wardIdOf(session);
    // 토큰 없이 연결된 경우(permit-all)는 null 이라 끊지 않는다
    Instant expiresAt =
        (Instant) session.getAttributes().get(WardHandshakeInterceptor.EXPIRES_AT_ATTRIBUTE);
    WardSubscriber subscriber =
        new WardSubscriber(wardId, session, MAX_PENDING_MESSAGES, expiresAt);
    subscribersByWard
        .computeIfAbsent(wardId, k -> new ConcurrentHashMap<>())
        .put(session.getId(), subscriber);
    subscriber.start();
    log.debug(
        "ws connected ward={} session={} subscribers={}",
        wardId,
        session.getId(),
        subscriberCount(wardId));
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
    String wardId = wardIdOf(session);
    Map<String, WardSubscriber> subscribers = subscribersByWard.get(wardId);
    if (subscribers != null) {
      WardSubscriber subscriber = subscribers.remove(session.getId());
      if (subscriber != null) {
        subscriber.stop();
      }
    }
    log.debug("ws closed ward={} session={} status={}", wardId, session.getId(), status);
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    // 클라이언트 입력은 REST 로 받는다. 여기로 오는 메시지는 기록만 남긴다.
    log.debug("ws inbound ignored ward={} payload={}", wardIdOf(session), message.getPayload());
  }

  /**
   * 병동 구독자 전원의 보낼 줄에 봉투를 넣는다. 네트워크 전송은 기다리지 않는다. 구독자가 없어도 seq 는 올라가서 {@link #currentSeq} 가 보낸 메시지
   * 수와 맞는다.
   *
   * <p>여러 스레드(위치·경보 등)가 동시에 불러도 seq 를 매기고 줄에 넣는 동안 병동 단위로 잠가, 모든 구독자의 줄에 seq 오름차순으로 들어간다.
   */
  @Override
  public void broadcast(String wardId, String type, Object payload) {
    AtomicLong counter = seqByWard.computeIfAbsent(wardId, k -> new AtomicLong());
    synchronized (counter) {
      long seq = counter.incrementAndGet();
      Map<String, WardSubscriber> subscribers = subscribersByWard.getOrDefault(wardId, Map.of());
      if (subscribers.isEmpty()) {
        return;
      }
      TextMessage message =
          new TextMessage(
              objectMapper.writeValueAsString(new Envelope(type, seq, Instant.now(), payload)));
      subscribers.forEach(
          (sessionId, subscriber) -> {
            if (!subscriber.offer(message)) {
              log.warn("ws too slow, closing ward={} session={}", wardId, sessionId);
              subscribers.remove(sessionId);
              subscriber.close(CloseStatus.SESSION_NOT_RELIABLE);
            }
          });
    }
  }

  @Override
  public long currentSeq(String wardId) {
    AtomicLong counter = seqByWard.get(wardId);
    return counter == null ? 0 : counter.get();
  }

  public int subscriberCount(String wardId) {
    return subscribersByWard.getOrDefault(wardId, Map.of()).size();
  }

  static String wardIdOf(WebSocketSession session) {
    return wardIdOf(session.getUri());
  }

  static String wardIdOf(URI uri) {
    if (uri == null || uri.getPath() == null) {
      return "unknown";
    }
    String path = uri.getPath();
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
