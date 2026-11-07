package com.ssafy.nightingale.charting.send;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 전송 메트릭 발생 지점. 수집 인프라는 후순위라 MeterRegistry 가 없으면 아무것도 안 함
 *
 * <ul>
 *   <li>{@code nightingale.emr.send.result{outcome, error}}: 시도
 *       결과(sent·retry·failed·unknown·stale·payload_failed)
 *   <li>{@code nightingale.emr.send.rejected}: 큐가 차서 버린 작업(DB 상태로 회수됨)
 * </ul>
 */
@Component
class DraftSendMetrics {

  private final MeterRegistry registry;

  DraftSendMetrics(ObjectProvider<MeterRegistry> registry) {
    this.registry = registry.getIfAvailable();
  }

  void result(String outcome, String error) {
    if (registry != null) {
      registry
          .counter(
              "nightingale.emr.send.result",
              "outcome",
              outcome,
              "error",
              error == null ? "none" : error)
          .increment();
    }
  }

  void rejected() {
    if (registry != null) {
      registry.counter("nightingale.emr.send.rejected").increment();
    }
  }
}
