package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.common.security.servicekey.ServiceIds;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 개발용 내부 API 의 접근 규칙. {@code nightingale.dev.enabled=true} 일 때만 등록된다. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
public class DevConfig {

  /** {@code /api/internal/dev} 아래는 재생 도구만 부른다. */
  @Bean
  InternalApiRule devInternalApiRule() {
    return InternalApiRule.of(InternalApiRule.PREFIX + "/dev/**", ServiceIds.REPLAY);
  }
}
