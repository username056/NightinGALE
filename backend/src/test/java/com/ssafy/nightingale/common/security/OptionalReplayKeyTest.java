package com.ssafy.nightingale.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.common.security.servicekey.ServiceIds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * 운영처럼 시연 입구가 꺼져 있고 REPLAY 키가 빈 값이어도 백엔드가 뜨는지 확인한다(S15P31C101-745). 운영 compose 는 서버 .env 에 키가 없으면
 * REPLAY_SERVICE_KEY 를 빈 값으로 넘긴다. 이 클래스가 뜨는 것 자체가 확인이다(빈 키로 기동이 막히면 컨텍스트가 실패한다).
 */
@TestPropertySource(
    properties = {"nightingale.dev.enabled=false", "nightingale.security.service-keys[REPLAY]="})
class OptionalReplayKeyTest extends AbstractIntegrationTest {

  @Autowired private NightingaleProperties props;

  @Test
  void startsWithoutReplayKeyWhenDevApiIsOff() {
    assertThat(props.security().serviceKeys())
        .doesNotContainKey(ServiceIds.REPLAY)
        .containsKeys(ServiceIds.FALL_AI, ServiceIds.GATEWAY);
  }
}
