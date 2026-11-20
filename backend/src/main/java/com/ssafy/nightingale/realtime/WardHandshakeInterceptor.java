package com.ssafy.nightingale.realtime;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * 실시간 연결 보안(COM-02). 브라우저 WebSocket 은 Authorization 헤더를 못 붙이므로 토큰을 서브프로토콜로 받는다. URL 에 넣으면 접속 기록에
 * 남아서 쓰지 않는다.
 *
 * <pre>new WebSocket(url, ["bearer", token])  →  Sec-WebSocket-Protocol: bearer, &lt;token&gt;
 * </pre>
 *
 * <p>토큰이 없거나 틀리거나 만료되면 401, 다른 병동이면 403 으로 연결을 거부한다. 통과하면 간호사와 토큰 만료 시각을 세션에 넣어 두고, {@link
 * WardSubscriber} 가 만료 시각에 연결을 끊는다. 응답의 서브프로토콜({@code bearer})은 {@link WebSocketConfig} 가 돌려준다.
 *
 * <p>{@code permit-all}(local) 에서는 토큰 없이도 연결된다. 토큰이 오면 검증은 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WardHandshakeInterceptor implements HandshakeInterceptor {

  /** 서브프로토콜 목록에서 토큰 앞에 오는 표시. 서버는 응답에 이 값만 돌려준다. */
  public static final String BEARER_PROTOCOL = "bearer";

  static final String NURSE_ATTRIBUTE = "nurse";
  static final String EXPIRES_AT_ATTRIBUTE = "tokenExpiresAt";

  private static final String SEC_WEBSOCKET_PROTOCOL = "Sec-WebSocket-Protocol";

  private final JwtDecoder jwtDecoder;
  private final NightingaleProperties props;

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    String token = bearerToken(request.getHeaders().getValuesAsList(SEC_WEBSOCKET_PROTOCOL));
    if (token == null) {
      if (props.security().permitAll()) {
        return true;
      }
      return reject(response, HttpStatus.UNAUTHORIZED, "no token", request);
    }

    Jwt jwt;
    try {
      jwt = jwtDecoder.decode(token);
    } catch (JwtException e) {
      return reject(response, HttpStatus.UNAUTHORIZED, e.getMessage(), request);
    }

    NurseRef nurse = TokenService.toNurseRef(jwt);
    String wardId = WardSocketHandler.wardIdOf(request.getURI());
    if (!wardId.equals(nurse.wardId())) {
      return reject(
          response, HttpStatus.FORBIDDEN, "ward " + nurse.wardId() + " != " + wardId, request);
    }

    attributes.put(NURSE_ATTRIBUTE, nurse);
    attributes.put(EXPIRES_AT_ATTRIBUTE, jwt.getExpiresAt());
    return true;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {}

  /** {@code ["bearer", "<토큰>"]} 에서 bearer 바로 뒤 값을 꺼낸다. 없으면 null. */
  static String bearerToken(List<String> protocols) {
    int index = protocols.indexOf(BEARER_PROTOCOL);
    if (index < 0 || index + 1 >= protocols.size()) {
      return null;
    }
    String token = protocols.get(index + 1);
    return token.isBlank() ? null : token;
  }

  /** 거절 사유는 운영(INFO)에도 남긴다. 401·403 은 Nginx 접속 기록에 코드만 남아 이유를 알 수 없었다. 토큰 값은 적지 않는다 */
  private static boolean reject(
      ServerHttpResponse response, HttpStatus status, String reason, ServerHttpRequest request) {
    log.info(
        "ws handshake rejected {} {} client={}: {}",
        status.value(),
        request.getURI().getPath(),
        ConnectionLabels.clientOf(request.getHeaders(), request.getRemoteAddress()),
        reason);
    response.setStatusCode(status);
    return false;
  }
}
