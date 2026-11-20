package com.ssafy.nightingale.realtime;

import com.ssafy.nightingale.nurse.domain.NurseRef;
import java.net.InetSocketAddress;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.WebSocketSession;

/**
 * WebSocket 운영 로그에 붙이는 짧은 표시. 연결이 끊긴 원인을 서버 로그만으로 좁힐 수 있게 누가(간호사·앱/웹·IP) 연결했고 어떤 코드로 닫혔는지 적는다. 토큰
 * 값은 적지 않는다.
 */
final class ConnectionLabels {

  /** User-Agent 를 모를 때 적는 값 */
  private static final String UNKNOWN = "-";

  /** 앱·웹이 아닌 User-Agent 는 이 길이까지만 적는다 */
  private static final int MAX_AGENT_LENGTH = 40;

  private ConnectionLabels() {}

  /** 연결한 간호사의 직원 번호. 토큰 없이 연결했으면(permit-all) {@code -} */
  static String nurseOf(WebSocketSession session) {
    Map<String, Object> attributes = session.getAttributes();
    if (attributes != null
        && attributes.get(WardHandshakeInterceptor.NURSE_ATTRIBUTE) instanceof NurseRef nurse) {
      return nurse.staffId();
    }
    return UNKNOWN;
  }

  /**
   * 예) {@code app 203.0.113.10}. 앱(OkHttp)·웹(브라우저)과 접속 IP. 서버 앞 Nginx 가 넘긴 원래 IP 다(prod 의
   * forward-headers)
   */
  static String clientOf(WebSocketSession session) {
    return clientOf(session.getHandshakeHeaders(), session.getRemoteAddress());
  }

  static String clientOf(HttpHeaders headers, InetSocketAddress remote) {
    String agent = headers == null ? null : headers.getFirst(HttpHeaders.USER_AGENT);
    return kindOf(agent) + " " + addressOf(remote);
  }

  /** 닫기 코드가 보통 무엇을 뜻하는지. 1000 은 앱·웹이 스스로 닫은 것이라 화면 이동인지 앱 오류인지는 서버가 알 수 없다 */
  static String meaningOf(int code) {
    return switch (code) {
      case 1000 -> "closed by client";
      case 1001 -> "going away (page closed or server stopping)";
      case 1006 -> "no close frame (network lost or app killed)";
      case 1011 -> "server error";
      case 4401 -> "token expired (closed by server)";
      case 4500 -> "too slow or send failed (closed by server)";
      default -> UNKNOWN;
    };
  }

  private static String kindOf(String agent) {
    if (agent == null || agent.isBlank()) {
      return UNKNOWN;
    }
    if (agent.contains("okhttp")) {
      return "app";
    }
    if (agent.startsWith("Mozilla/")) {
      return "web";
    }
    return agent.length() <= MAX_AGENT_LENGTH ? agent : agent.substring(0, MAX_AGENT_LENGTH);
  }

  private static String addressOf(InetSocketAddress remote) {
    if (remote == null) {
      return UNKNOWN;
    }
    return remote.getAddress() != null
        ? remote.getAddress().getHostAddress()
        : remote.getHostString();
  }
}
