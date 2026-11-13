package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import java.io.EOFException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

/**
 * 연결이 끊긴 원인을 운영 로그(INFO)만으로 좁힐 수 있는지 확인한다. 누가(간호사·앱/웹·IP) 연결했고, 어떤 닫기 코드로 얼마나 연결돼 있다 닫혔는지, 네트워크 오류가
 * 났는지가 남아야 한다. 가짜 세션이라 Docker 가 필요 없다.
 */
@ExtendWith(OutputCaptureExtension.class)
class WardSocketConnectionLogTest {

  private static final String WARD_ID = "ward-log";

  private final WardSocketHandler handler = new WardSocketHandler(JsonMapper.builder().build());

  @Test
  void connectAndCloseAreLoggedWithNurseClientAndCloseCode(CapturedOutput output) throws Exception {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    WebSocketSession session = session("s1", "okhttp/4.12.0", received);

    handler.afterConnectionEstablished(session);
    // 전송 스레드는 보낸 뒤에 수를 센다. 두 번째를 받았으면 첫 번째는 이미 세어져 있다
    handler.broadcast(WARD_ID, "test.ping", List.of());
    handler.broadcast(WARD_ID, "test.ping", List.of());
    assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull();
    assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull();
    handler.afterConnectionClosed(session, CloseStatus.NO_CLOSE_FRAME);

    assertThat(output)
        .contains("ws connected ward=ward-log session=s1 nurse=N-7 client=app 121.0.0.9")
        .contains(
            "ws closed ward=ward-log session=s1 nurse=N-7 client=app 121.0.0.9 code=1006"
                + " (no close frame (network lost or app killed)) reason=- connectedFor=")
        .containsPattern("connectedFor=[0-9]+s sent=[12]");
  }

  @Test
  void transportErrorIsLoggedAsWarning(CapturedOutput output) throws Exception {
    WebSocketSession session = session("s2", "Mozilla/5.0 (Windows NT 10.0)", null);

    handler.afterConnectionEstablished(session);
    handler.handleTransportError(session, new EOFException("connection reset"));

    assertThat(output)
        .contains(
            "ws transport error ward=ward-log session=s2 nurse=N-7 client=web 121.0.0.9:"
                + " EOFException: connection reset");
  }

  @Test
  void closeCodesHaveMeanings() {
    assertThat(ConnectionLabels.meaningOf(1000)).isEqualTo("closed by client");
    assertThat(ConnectionLabels.meaningOf(4401)).contains("token expired");
    assertThat(ConnectionLabels.meaningOf(4500)).contains("closed by server");
    assertThat(ConnectionLabels.meaningOf(3000)).isEqualTo("-");
  }

  @Test
  void clientWithoutHeadersOrAddressIsDash() {
    assertThat(ConnectionLabels.clientOf(null, null)).isEqualTo("- -");
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.USER_AGENT, "curl/8.0");
    assertThat(ConnectionLabels.clientOf(headers, null)).isEqualTo("curl/8.0 -");
  }

  private static WebSocketSession session(
      String id, String userAgent, BlockingQueue<String> received) throws Exception {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(
        WardHandshakeInterceptor.NURSE_ATTRIBUTE,
        new NurseRef("N-7", "간호사", "NURSE", WARD_ID, Shift.DAY));
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.USER_AGENT, userAgent);
    when(session.getId()).thenReturn(id);
    when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/wards/" + WARD_ID));
    when(session.getAttributes()).thenReturn(attributes);
    when(session.getHandshakeHeaders()).thenReturn(headers);
    when(session.getRemoteAddress()).thenReturn(new InetSocketAddress("121.0.0.9", 50000));
    when(session.isOpen()).thenReturn(true);
    if (received != null) {
      doAnswer(
              invocation -> {
                received.add(invocation.<TextMessage>getArgument(0).getPayload());
                return null;
              })
          .when(session)
          .sendMessage(any());
    }
    return session;
  }
}
