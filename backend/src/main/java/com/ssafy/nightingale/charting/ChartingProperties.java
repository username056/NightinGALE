package com.ssafy.nightingale.charting;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** application.yaml 의 {@code nightingale.charting.*} 설정 */
@ConfigurationProperties(prefix = "nightingale.charting")
public record ChartingProperties(@DefaultValue DraftGeneration draftGeneration) {

  /**
   * 접수 후 초안 자동 생성(#320)
   *
   * @param enabled false 면 접수 이벤트를 받아도 초안을 만들지 않음. 테스트는 꺼 두고 필요한 테스트만 켬(실제 GMS 호출 방지)
   * @param threads 동시에 처리할 접수 수. GMS 응답 대기(최대 20초) 동안 스레드 하나를 붙잡음
   * @param queueCapacity 대기 가능한 접수 수. 넘치면 그 접수는 초안 없이 남음(알려진 한계, 경고 로그)
   */
  public record DraftGeneration(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("4") int threads,
      @DefaultValue("50") int queueCapacity) {}
}
