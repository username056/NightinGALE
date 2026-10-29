package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재생 도구가 보낸 계산된 위치를 그 병동 대시보드에 {@code position.updated} 로 그대로 밀어 준다.
 *
 * <p>서버의 위치 계산(positioning)을 거치지 않고 저장도 하지 않는다. 대시보드 표시 확인과 시연에만 쓴다.
 */
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevPositionController {

  private final RealtimePublisher realtimePublisher;

  @PostMapping("/wards/{wardId}/positions")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void publish(@PathVariable String wardId, @Valid @RequestBody ReplayedPosition position) {
    realtimePublisher.broadcast(
        wardId, MessageTypes.POSITION_UPDATED, position.toPositionUpdated());
  }
}
