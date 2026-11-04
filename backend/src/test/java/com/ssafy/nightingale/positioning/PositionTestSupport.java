package com.ssafy.nightingale.positioning;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** 위치 테스트가 같이 쓰는 설정값·가짜 통로·메시지 만들기. */
final class PositionTestSupport {

  static final long MEASURED_AT_MS = 1_730_000_000_123L;

  private PositionTestSupport() {}

  /** 기본값과 같은 설정(3초 stale, 30초 unknown, 500ms 간격). MQTT 는 테스트가 따로 넣는다 */
  static NightingaleProperties props(NightingaleProperties.Mqtt mqtt) {
    return new NightingaleProperties(
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        new NightingaleProperties.Positioning(
            mqtt,
            Duration.ofSeconds(3),
            Duration.ofSeconds(30),
            Duration.ofMillis(500),
            Duration.ofSeconds(60)));
  }

  static PositionReport valid(String tagCode, double x, double y, String zone, long measuredAtMs) {
    return new PositionReport(
        tagCode, TargetKind.PATIENT_TAG, x, y, zone, PositionState.VALID, measuredAtMs);
  }

  static PositionReport report(
      String tagCode, Double x, Double y, String zone, PositionState state, long measuredAtMs) {
    return new PositionReport(tagCode, TargetKind.PATIENT_TAG, x, y, zone, state, measuredAtMs);
  }

  /** 보낸 메시지를 모으는 가짜 통로 */
  static final class Recorder implements RealtimePublisher {
    final List<Sent> sent = new CopyOnWriteArrayList<>();

    @Override
    public void broadcast(String wardId, String type, Object payload) {
      sent.add(new Sent(wardId, type, payload));
    }

    @Override
    public long currentSeq(String wardId) {
      return 0;
    }

    List<PositionUpdated> positionsFor(String tagCode) {
      return sent.stream()
          .filter(s -> s.payload() instanceof PositionUpdated)
          .map(s -> (PositionUpdated) s.payload())
          .filter(p -> p.targetId().equals(tagCode))
          .toList();
    }
  }

  record Sent(String wardId, String type, Object payload) {}
}
