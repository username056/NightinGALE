package com.ssafy.nightingale.realtime;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * 구독자 한 명(웹·앱 연결 하나)의 보낼 줄과 전담 전송 스레드.
 *
 * <p>{@link WardSocketHandler#broadcast} 는 줄에 넣기만 하고 바로 돌아간다. 실제 전송은 연결마다 하나씩 있는 전담 스레드가 줄에서 넣은
 * 순서대로 꺼내 한다. 그래서 응답 없는 연결이 있어도 그 연결의 줄만 쌓이고, 다른 구독자와 broadcast 를 부른 쪽은 기다리지 않는다. 연결 하나에 전송하는 스레드가
 * 하나뿐이라 동시 전송 오류도 생기지 않는다.
 *
 * <p>토큰 만료 시각이 있으면 그때 {@link #TOKEN_EXPIRED} 로 연결을 끊는다. 토큰은 연결할 때 한 번만 확인하므로, 끊지 않으면 만료된 뒤에도 계속 받게
 * 된다.
 */
@Slf4j
final class WardSubscriber {

  /** 토큰 만료로 끊음. 클라이언트는 이 코드면 같은 토큰으로 재연결하지 말고 다시 로그인한다. 4000~4999 는 앱이 정해 쓰는 코드. */
  static final CloseStatus TOKEN_EXPIRED = new CloseStatus(4401, "token expired");

  private final String wardId;
  private final WebSocketSession session;
  private final BlockingQueue<TextMessage> outbox;
  private final Instant expiresAt;
  private final Thread sender;

  /** 연결된 시각. 운영 로그에 연결 유지 시간을 적는 데 쓴다 */
  private final Instant connectedAt = Instant.now();

  /** 실제로 보낸 메시지 수. 전송 스레드만 올리고 로그 쓰는 쪽이 읽는다 */
  private final AtomicLong sent = new AtomicLong();

  /**
   * @param expiresAt 토큰 만료 시각. null 이면 끊지 않는다(토큰 없이 연결된 permit-all)
   */
  WardSubscriber(String wardId, WebSocketSession session, int capacity, Instant expiresAt) {
    this.wardId = wardId;
    this.session = session;
    this.outbox = new ArrayBlockingQueue<>(capacity);
    this.expiresAt = expiresAt;
    this.sender = Thread.ofVirtual().name("ws-send-" + session.getId()).unstarted(this::drain);
  }

  void start() {
    sender.start();
  }

  /** 줄에 넣는다. 기다리지 않는다. 줄이 꽉 찼으면(클라이언트가 못 따라옴) false. */
  boolean offer(TextMessage message) {
    return outbox.offer(message);
  }

  /** 연결된 뒤 지난 시간 */
  Duration connectedFor() {
    return Duration.between(connectedAt, Instant.now());
  }

  /** 지금까지 보낸 메시지 수 */
  long sentCount() {
    return sent.get();
  }

  /** 전송을 멈춘다. 연결이 이미 닫혔을 때 부른다. */
  void stop() {
    sender.interrupt();
  }

  /** 전송을 멈추고 연결을 닫는다. 닫기도 네트워크를 기다릴 수 있어 별도 스레드에서 해서 부른 쪽이 기다리지 않게 한다. */
  void close(CloseStatus status) {
    stop();
    Thread.ofVirtual()
        .name("ws-close-" + session.getId())
        .start(
            () -> {
              try {
                session.close(status);
              } catch (IOException ignored) {
                // 이미 끊긴 연결이면 afterConnectionClosed 에서 정리된다.
              }
            });
  }

  private void drain() {
    try {
      while (true) {
        TextMessage message = next();
        if (expired()) {
          log.info("ws token expired, closing ward={} session={}", wardId, session.getId());
          close(TOKEN_EXPIRED);
          return;
        }
        if (message == null) {
          continue;
        }
        if (!session.isOpen()) {
          return;
        }
        session.sendMessage(message);
        sent.incrementAndGet();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      // 보내다 깨진 연결은 닫는다. 닫히면 afterConnectionClosed 가 구독자 목록에서 뺀다.
      log.warn("ws send failed ward={} session={}: {}", wardId, session.getId(), e.getMessage());
      close(CloseStatus.SESSION_NOT_RELIABLE);
    }
  }

  /** 다음 메시지. 만료 시각이 있으면 그때까지만 기다리고, 그 사이 메시지가 없으면 null. */
  private TextMessage next() throws InterruptedException {
    if (expiresAt == null) {
      return outbox.take();
    }
    long waitMillis = Math.max(0, Duration.between(Instant.now(), expiresAt).toMillis());
    return outbox.poll(waitMillis, TimeUnit.MILLISECONDS);
  }

  private boolean expired() {
    return expiresAt != null && !Instant.now().isBefore(expiresAt);
  }
}
