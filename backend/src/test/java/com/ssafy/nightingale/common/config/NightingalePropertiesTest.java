package com.ssafy.nightingale.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * 서비스 키 설정 묶기(S15P31C101-745). 운영 compose 는 시연용 REPLAY 키를 비어 있어도 넘기므로, 빈 키는 설정하지 않은 것으로 보고 뺀다. 그
 * 서비스를 허용하는 규칙이 있으면 기동을 막는 것은 SecurityConfig 몫이다.
 */
class NightingalePropertiesTest {

  @Test
  void emptyServiceKeyIsLeftOut() {
    NightingaleProperties.Security security =
        bindSecurity(
            Map.of(
                "nightingale.security.service-keys[FALL_AI]", "fall-ai-key",
                "nightingale.security.service-keys[GATEWAY]", "gateway-key",
                "nightingale.security.service-keys[REPLAY]", ""));

    assertThat(security.serviceKeys())
        .containsOnly(entry("FALL_AI", "fall-ai-key"), entry("GATEWAY", "gateway-key"));
  }

  @Test
  void blankServiceKeyIsLeftOut() {
    NightingaleProperties.Security security =
        bindSecurity(
            Map.of(
                "nightingale.security.service-keys[FALL_AI]", "fall-ai-key",
                "nightingale.security.service-keys[REPLAY]", "   "));

    assertThat(security.serviceKeys()).containsOnly(entry("FALL_AI", "fall-ai-key"));
  }

  @Test
  void setReplayKeyIsKept() {
    NightingaleProperties.Security security =
        bindSecurity(Map.of("nightingale.security.service-keys[REPLAY]", "replay-key"));

    assertThat(security.serviceKeys()).containsOnly(entry("REPLAY", "replay-key"));
  }

  @Test
  void noServiceKeysIsEmpty() {
    NightingaleProperties.Security security =
        bindSecurity(Map.of("nightingale.security.permit-all", "false"));

    assertThat(security.serviceKeys()).isEmpty();
  }

  private static NightingaleProperties.Security bindSecurity(Map<String, String> properties) {
    return new Binder(new MapConfigurationPropertySource(properties))
        .bindOrCreate("nightingale.security", NightingaleProperties.Security.class);
  }
}
