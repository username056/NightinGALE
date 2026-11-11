package com.ssafy.nightingale.fall.detect;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * mmWave(C4001) 로 가속도 낙상을 확인한다. 가속도 낙상이 먼저 나고, 그 뒤 센서가 사람 있음(1) → 없음(0)으로 바뀌면(넘어져 움직임이 멈춤) 확인된 것으로
 * 본다.
 *
 * <ul>
 *   <li>인정 구간: 첫 경보 창 끝 {@code - lookBack} ~ {@code + confirmWindow}. 그 안의 1 → 0 만 본다. 이미 0 이던 것(바뀜
 *       없음)은 확인이 아니다
 *   <li>구간이 끝나고 {@code grace} 가 지나도 없으면 버린다(경보 없음)
 *   <li>센서가 하나라 어느 센서의 바뀜이든 모든 태그에 쓴다(병실별 연결은 아직 없음)
 *   <li>바뀐 순간은 게이트웨이가 "몇 ms 전" 으로 보내고 서버 수신 시각에서 빼서 잡는다(보드 시계를 맞추지 않아도 된다)
 *   <li>기록은 메모리에만 {@code keep} 동안 둔다. 서버를 다시 켜면 비어서, 그 사이 낙상은 다음 바뀜을 기다린다
 * </ul>
 */
@Slf4j
@Component
public class MmwaveGate implements FallConfirm {

  private final NightingaleProperties.Mmwave settings;
  private final Clock clock;
  private final ConcurrentMap<String, Sensor> sensors = new ConcurrentHashMap<>();

  @Autowired
  public MmwaveGate(NightingaleProperties props) {
    this(props.fall().mmwave(), Clock.systemUTC());
  }

  MmwaveGate(NightingaleProperties.Mmwave settings, Clock clock) {
    this.settings = settings;
    this.clock = clock;
  }

  public boolean enabled() {
    return settings.gate();
  }

  /**
   * 센서 보고 하나를 기록한다.
   *
   * @param present 지금 상태(사람 있음)
   * @param changes 지난 보고 뒤 바뀐 순간들(오래된 것부터). 각각 {@code ageMs} 전에 {@code present} 로 바뀜
   * @param receivedAt 서버 수신 시각
   * @return 사람 있음 → 없음으로 바뀐 수
   */
  public int record(
      String sensorId, boolean present, Iterable<Change> changes, Instant receivedAt) {
    Sensor sensor = sensors.computeIfAbsent(sensorId, id -> new Sensor());
    int drops = 0;
    synchronized (sensor) {
      for (Change change : changes) {
        Instant at = receivedAt.minusMillis(Math.max(0, change.ageMs()));
        if (sensor.add(at, change.present())) {
          drops++;
          log.info("mmwave present -> absent sensor={} at={}", sensorId, at);
        }
      }
      // 보고의 지금 상태가 기준이다. 첫 보고(바뀜 없음)로 상태를 알게 되고, 바뀜 기록이 빠져도 다음 보고에서 맞춰진다
      sensor.last = present;
      sensor.prune(receivedAt.minus(settings.keep()));
    }
    return drops;
  }

  @Override
  public Decision check(FallAlarm alarm) {
    if (!settings.gate()) {
      return Decision.confirmed(null);
    }
    Instant from = alarm.firstWindowEndAt().minus(settings.lookBack());
    Instant to = alarm.firstWindowEndAt().plus(settings.confirmWindow());
    Map.Entry<String, Instant> drop = firstDrop(from, to);
    if (drop != null) {
      Map<String, Object> radar = new LinkedHashMap<>();
      radar.put("sensor", "c4001");
      radar.put("sensorId", drop.getKey());
      radar.put("absentAt", drop.getValue().toString());
      radar.put(
          "afterFallMs", Duration.between(alarm.firstWindowEndAt(), drop.getValue()).toMillis());
      return Decision.confirmed(radar);
    }
    if (clock.instant().isAfter(to.plus(settings.grace()))) {
      return Decision.EXPIRED;
    }
    return Decision.WAITING;
  }

  /** from ~ to 사이 가장 이른 1 → 0. 없으면 null */
  private Map.Entry<String, Instant> firstDrop(Instant from, Instant to) {
    Map.Entry<String, Instant> best = null;
    for (Map.Entry<String, Sensor> entry : sensors.entrySet()) {
      Sensor sensor = entry.getValue();
      synchronized (sensor) {
        for (Instant at : sensor.drops) {
          if (!at.isBefore(from) && !at.isAfter(to)) {
            if (best == null || at.isBefore(best.getValue())) {
              best = Map.entry(entry.getKey(), at);
            }
            break;
          }
        }
      }
    }
    return best;
  }

  /**
   * 바뀐 순간 하나.
   *
   * @param ageMs 게이트웨이가 보낼 때 기준 몇 ms 전에 바뀌었는지
   * @param present 바뀐 뒤 상태
   */
  public record Change(long ageMs, boolean present) {}

  /** 센서 하나의 기록. 그 센서 객체로 잠그고 쓴다 */
  private static final class Sensor {

    /** 사람 있음 → 없음으로 바뀐 시각, 오래된 것부터 */
    private final Deque<Instant> drops = new ArrayDeque<>();

    /** 마지막으로 안 상태. null 이면 모름(첫 보고 전) */
    private Boolean last;

    /**
     * @return 이번이 1 → 0 이면 true. 모르는 상태에서 0 이 된 것은 바뀜으로 치지 않는다
     */
    boolean add(Instant at, boolean now) {
      boolean drop = Boolean.TRUE.equals(last) && !now;
      last = now;
      if (drop) {
        drops.addLast(at);
      }
      return drop;
    }

    void prune(Instant before) {
      while (!drops.isEmpty() && drops.peekFirst().isBefore(before)) {
        drops.removeFirst();
      }
    }
  }
}
