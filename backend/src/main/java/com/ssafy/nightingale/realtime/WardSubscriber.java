package com.ssafy.nightingale.realtime;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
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
 */
@Slf4j
final class WardSubscriber {

  private final String wardId;
  private final WebSocketSession session;
  private final BlockingQueue<TextMessage> outbox;
  private final Thread sender;

  WardSubscriber(String wardId, WebSocketSession session, int capacity) {
    this.wardId = wardId;
    this.session = session;
    this.outbox = new ArrayBlockingQueue<>(capacity);
    this.sender = Thread.ofVirtual().name("ws-send-" + session.getId()).unstarted(this::drain);
  }

  void start() {
    sender.start();
  }

  /** 줄에 넣는다. 기다리지 않는다. 줄이 꽉 찼으면(클라이언트가 못 따라옴) false. */
  boolean offer(TextMessage message) {
    return outbox.offer(message);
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
        TextMessage message = outbox.take();
        if (!session.isOpen()) {
          return;
        }
        session.sendMessage(message);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      // 보내다 깨진 연결은 닫는다. 닫히면 afterConnectionClosed 가 구독자 목록에서 뺀다.
      log.warn("ws send failed ward={} session={}: {}", wardId, session.getId(), e.getMessage());
      close(CloseStatus.SESSION_NOT_RELIABLE);
    }
  }
}
