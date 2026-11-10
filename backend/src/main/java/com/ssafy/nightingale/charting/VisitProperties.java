package com.ssafy.nightingale.charting;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * application.yaml 의 {@code nightingale.visit.*} 설정
 *
 * @param maxDuration 이 시간이 지나도 열려 있는 방문은 서버가 TIMEOUT 으로 닫는다. 종료 시각은 시작 + 이 시간
 * @param timeoutCheckEnabled false 면 자동 종료 스케줄러가 아무것도 하지 않는다. 테스트는 꺼 두고 직접 부른다
 */
@ConfigurationProperties(prefix = "nightingale.visit")
public record VisitProperties(
    @DefaultValue("30m") Duration maxDuration, @DefaultValue("true") boolean timeoutCheckEnabled) {

  public VisitProperties {
    if (maxDuration.isNegative() || maxDuration.isZero()) {
      throw new IllegalArgumentException("최대 방문 시간은 양수여야 합니다");
    }
  }
}
