package com.ssafy.nightingale.approach;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 태그별 접근 상태(메모리). 반경 안에 연속으로 {@code dwellSeconds} 이상 있으면 한 번 경보하고, 반경을 벗어나 {@code rearmSeconds} 가
 * 지나면 다시 경보할 수 있다. 순수 계산이라 DB·Spring 없이 테스트한다.
 *
 * <p>한 번의 "접근"을 에피소드라고 부른다. 에피소드 시작 시각은 경보의 eventId 에 들어가 같은 접근을 두 번 저장하지 않게 한다.
 */
public final class ApproachTracker {

  public enum Decision {
    /** 아무것도 하지 않는다 */
    NONE,
    /** 이번에 경보를 낸다 */
    TRIGGER
  }

  /**
   * @param episodeStart 반경 안에 처음 들어온 시각
   * @param lastWithin 마지막으로 반경 안에 있던 시각
   * @param alerted 이 에피소드에서 경보를 냈는지
   */
  record State(Instant episodeStart, Instant lastWithin, boolean alerted) {}

  private final Duration dwell;
  private final Duration rearm;
  private final Map<String, State> states = new ConcurrentHashMap<>();

  public ApproachTracker(int dwellSeconds, int rearmSeconds) {
    this.dwell = Duration.ofSeconds(Math.max(0, dwellSeconds));
    this.rearm = Duration.ofSeconds(Math.max(0, rearmSeconds));
  }

  /**
   * 한 태그의 이번 관측을 반영한다.
   *
   * @param key 태그 코드
   * @param within 지금 반경 안(또는 구역 안)인지
   * @param now 관측 시각
   */
  public Decision update(String key, boolean within, Instant now) {
    State s = states.get(key);
    if (!within) {
      // 벗어난 지 rearm 이 지나면 잊는다. 그 전에 돌아오면 같은 에피소드
      if (s != null && Duration.between(s.lastWithin(), now).compareTo(rearm) > 0) {
        states.remove(key);
      }
      return Decision.NONE;
    }
    if (s == null || Duration.between(s.lastWithin(), now).compareTo(rearm) > 0) {
      s = new State(now, now, false);
    } else {
      s = new State(s.episodeStart(), now, s.alerted());
    }
    if (!s.alerted() && Duration.between(s.episodeStart(), now).compareTo(dwell) >= 0) {
      states.put(key, new State(s.episodeStart(), now, true));
      return Decision.TRIGGER;
    }
    states.put(key, s);
    return Decision.NONE;
  }

  /** 지금 에피소드의 시작 시각. 경보 eventId 용 */
  public Optional<Instant> episodeStart(String key) {
    return Optional.ofNullable(states.get(key)).map(State::episodeStart);
  }

  /** 추적 중인 태그 수. 테스트·상태 확인용 */
  public int size() {
    return states.size();
  }
}
