package com.ssafy.nightingale.realtime;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** {@code /ws/wards/{wardId}} 에 {@link WardSocketHandler} 를 붙인다. 허용 Origin 은 CORS 설정과 같다. */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

  public static final String WARD_PATH = "/ws/wards/{wardId}";

  private final WardSocketHandler wardSocketHandler;
  private final NightingaleProperties props;

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry
        .addHandler(wardSocketHandler, WARD_PATH)
        .setAllowedOrigins(props.cors().allowedOrigins().toArray(String[]::new));
  }
}
