package com.ssafy.nightingale.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/**
 * 운영과 같은 보안(permit-all=false)에서 실시간 연결의 토큰 확인(COM-02). 토큰은 서브프로토콜 {@code ["bearer", 토큰]} 으로 보낸다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "nightingale.security.permit-all=false")
@ActiveProfiles("test")
class WardSocketAuthTest {

  private static final String WARD_ID = "ward-auth";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TokenService tokenService;
  @Autowired private JwtEncoder jwtEncoder;
  @Autowired private WardHandshakeInterceptor interceptor;
  @Autowired private WardSocketHandler handler;
  @Autowired private ObjectMapper objectMapper;

  @Test
  void validTokenConnectsWithBearerProtocolAndReceivesMessages() throws Exception {
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    WebSocketSession session = connect(WARD_ID, List.of("bearer", token(WARD_ID)), received);
    try {
      // 서버가 bearer 를 돌려주지 않으면 브라우저는 연결을 끊는다
      assertThat(session.getAcceptedProtocol()).isEqualTo("bearer");
      waitUntilSubscribed(WARD_ID, 1);

      handler.broadcast(WARD_ID, "test.ping", Map.of());

      String json = received.poll(5, TimeUnit.SECONDS);
      assertThat(json).isNotNull();
      assertThat(objectMapper.readValue(json, Envelope.class).type()).isEqualTo("test.ping");
    } finally {
      session.close();
    }
  }

  @Test
  void connectionWithoutTokenIsRejected() {
    assertThatThrownBy(() -> connect(WARD_ID, List.of(), new LinkedBlockingQueue<>()))
        .isInstanceOf(ExecutionException.class);
    assertThat(handshakeStatus(WARD_ID, null)).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void brokenTokenIsRejected() {
    assertThatThrownBy(
            () -> connect(WARD_ID, List.of("bearer", "not-a-token"), new LinkedBlockingQueue<>()))
        .isInstanceOf(ExecutionException.class);
    assertThat(handshakeStatus(WARD_ID, "bearer, not-a-token")).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void expiredTokenIsRejected() {
    String expired =
        tokenService.issue(nurse(WARD_ID), Instant.now().minus(Duration.ofDays(1))).value();

    assertThat(handshakeStatus(WARD_ID, "bearer, " + expired)).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void tokenForAnotherWardIsForbidden() {
    assertThatThrownBy(
            () ->
                connect(
                    WARD_ID, List.of("bearer", token("ward-other")), new LinkedBlockingQueue<>()))
        .isInstanceOf(ExecutionException.class);
    assertThat(handshakeStatus(WARD_ID, "bearer, " + token("ward-other")))
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  /** 서명은 맞아도 근무조 값이 없으면 변환 단계의 500 이 아니라 401 로 거부한다. */
  @Test
  void tokenWithoutShiftIsRejected() {
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(TokenService.ISSUER)
            .subject("N-001")
            .issuedAt(now)
            .expiresAt(now.plus(Duration.ofHours(1)))
            .claim("name", "간호사 A")
            .claim("role", "NURSE")
            .claim("wardId", WARD_ID)
            .build();
    String token =
        jwtEncoder
            .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();

    assertThat(handshakeStatus(WARD_ID, "bearer, " + token)).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void bearerTokenIsTheValueRightAfterBearer() {
    assertThat(WardHandshakeInterceptor.bearerToken(List.of("bearer", "abc"))).isEqualTo("abc");
    assertThat(WardHandshakeInterceptor.bearerToken(List.of("v1", "bearer", "abc")))
        .isEqualTo("abc");
    assertThat(WardHandshakeInterceptor.bearerToken(List.of("bearer"))).isNull();
    assertThat(WardHandshakeInterceptor.bearerToken(List.of("abc"))).isNull();
    assertThat(WardHandshakeInterceptor.bearerToken(List.of())).isNull();
  }

  private static NurseRef nurse(String wardId) {
    return new NurseRef("N-001", "간호사 A", "NURSE", wardId, Shift.DAY);
  }

  private String token(String wardId) {
    return tokenService.issue(nurse(wardId), Instant.now()).value();
  }

  /** 인터셉터만 불러 거부 상태 코드를 본다. 실제 연결에서는 클라이언트가 상태 코드를 알려 주지 않는다. */
  private HttpStatus handshakeStatus(String wardId, String protocolHeader) {
    MockHttpServletRequest servletRequest =
        new MockHttpServletRequest("GET", "/ws/wards/" + wardId);
    if (protocolHeader != null) {
      servletRequest.addHeader("Sec-WebSocket-Protocol", protocolHeader);
    }
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();
    Map<String, Object> attributes = new HashMap<>();
    boolean accepted =
        interceptor.beforeHandshake(
            new ServletServerHttpRequest(servletRequest),
            new ServletServerHttpResponse(servletResponse),
            handler,
            attributes);
    assertThat(accepted).isFalse();
    assertThat(attributes).isEmpty();
    return HttpStatus.valueOf(servletResponse.getStatus());
  }

  private WebSocketSession connect(
      String wardId, List<String> protocols, BlockingQueue<String> received) throws Exception {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    if (!protocols.isEmpty()) {
      headers.setSecWebSocketProtocol(protocols);
    }
    return new StandardWebSocketClient()
        .execute(
            new TextWebSocketHandler() {
              @Override
              protected void handleTextMessage(WebSocketSession s, TextMessage message) {
                received.add(message.getPayload());
              }
            },
            headers,
            URI.create("ws://localhost:" + port + "/ws/wards/" + wardId))
        .get(5, TimeUnit.SECONDS);
  }

  private void waitUntilSubscribed(String wardId, int count) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (handler.subscriberCount(wardId) < count && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertThat(handler.subscriberCount(wardId)).isEqualTo(count);
  }
}
