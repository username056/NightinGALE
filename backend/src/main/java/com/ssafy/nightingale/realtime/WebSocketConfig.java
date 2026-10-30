package com.ssafy.nightingale.realtime;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * {@code /ws/wards/{wardId}} 에 {@link WardSocketHandler} 를 붙인다. 허용 Origin 은 CORS 설정과 같다.
 *
 * <p>연결 때 {@link WardHandshakeInterceptor} 가 토큰을 확인한다. 브라우저는 요청한 서브프로토콜 중 하나를 응답에서 못 받으면 연결을 스스로
 * 끊으므로, 지원 서브프로토콜을 {@code bearer} 로 두어 응답에 돌려준다(토큰 값은 돌려주지 않는다).
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

  public static final String WARD_PATH = "/ws/wards/{wardId}";

  private final WardSocketHandler wardSocketHandler;
  private final WardHandshakeInterceptor wardHandshakeInterceptor;
  private final NightingaleProperties props;

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    DefaultHandshakeHandler handshakeHandler = new DefaultHandshakeHandler();
    handshakeHandler.setSupportedProtocols(WardHandshakeInterceptor.BEARER_PROTOCOL);
    registry
        .addHandler(wardSocketHandler, WARD_PATH)
        .setHandshakeHandler(handshakeHandler)
        .addInterceptors(wardHandshakeInterceptor)
        .setAllowedOrigins(props.cors().allowedOrigins().toArray(String[]::new));
  }
}
