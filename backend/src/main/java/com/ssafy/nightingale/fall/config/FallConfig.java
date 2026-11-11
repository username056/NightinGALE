package com.ssafy.nightingale.fall.config;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.common.security.servicekey.ServiceIds;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 낙상 내부 API 의 접근 규칙. 재생용 {@code /api/internal/dev/sensor-batches} 는 {@code DevConfig} 규칙(REPLAY)을
 * 따른다.
 */
@Configuration(proxyBeanMethods = false)
public class FallConfig {

  /** 가속도 묶음 수신(FD-01)은 게이트웨이만 부른다. */
  @Bean
  InternalApiRule sensorBatchInternalApiRule() {
    return InternalApiRule.of(InternalApiRule.PREFIX + "/sensor-batches", ServiceIds.GATEWAY);
  }

  /** 앵커 UWB 거리 수신(시험용)도 게이트웨이(앵커 C33)만 부른다. */
  @Bean
  InternalApiRule uwbRangeInternalApiRule() {
    return InternalApiRule.of(InternalApiRule.PREFIX + "/uwb-ranges", ServiceIds.GATEWAY);
  }

  /** mmWave(C4001) 상태 보고도 게이트웨이(앵커 A)만 부른다. */
  @Bean
  InternalApiRule mmwaveInternalApiRule() {
    return InternalApiRule.of(InternalApiRule.PREFIX + "/mmwave", ServiceIds.GATEWAY);
  }
}
