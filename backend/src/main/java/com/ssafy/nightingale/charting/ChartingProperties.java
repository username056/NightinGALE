package com.ssafy.nightingale.charting;

import java.time.Duration;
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
   * @param queueCapacity 대기 가능한 접수 수. 넘치면 경고 로그를 남기고 DB 예약을 회수한다.
   */
  public record DraftGeneration(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("4") int threads,
      @DefaultValue("50") int queueCapacity,
      @DefaultValue Recovery recovery,
      @DefaultValue Regeneration regeneration) {
    public DraftGeneration {
      if (threads < 1 || queueCapacity < 1) throw new IllegalArgumentException("생성 큐 설정은 양수여야 합니다");
    }
  }

  public record Recovery(
      @DefaultValue("60s") Duration interval,
      @DefaultValue("2m") Duration grace,
      @DefaultValue("24h") Duration window,
      @DefaultValue("20") int batchSize,
      @DefaultValue("5") int maxAttempts) {
    public Recovery {
      if (interval.isNegative()
          || interval.isZero()
          || grace.isNegative()
          || grace.isZero()
          || window.compareTo(grace) <= 0
          || batchSize < 1
          || maxAttempts < 1) throw new IllegalArgumentException("누락 회수 설정을 확인하세요");
    }
  }

  public record Regeneration(
      @DefaultValue("3") int maxAttempts, @DefaultValue("1m") Duration retryDelay) {
    public Regeneration {
      if (maxAttempts < 1 || retryDelay.isNegative() || retryDelay.isZero())
        throw new IllegalArgumentException("재생성 설정을 확인하세요");
    }
  }
}
